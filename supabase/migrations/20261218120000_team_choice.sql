-- Chacun choisit son camp au salon, et le tirage au sort se voit sur tous les téléphones à la fois.
--
-- game_players.role garde toujours une valeur : « chosen » dit si le joueur, l'hôte ou le tirage l'a
-- vraiment décidée. Le serveur n'exige pas que tous aient choisi : un joueur arrivé à l'instant du
-- lancement part fugitif, et les versions plus anciennes de l'app continuent de marcher.

alter table public.games add column drawn_at timestamptz;
alter table public.game_players add column chosen boolean not null default false;

alter function private.lobby(uuid) rename to lobby_without_teams;
create function private.lobby(p_game_id uuid) returns jsonb
language sql volatile security definer set search_path = '' as $$
    select v.lobby || jsonb_build_object(
        'drawn_at', private.epoch_ms(g.drawn_at),
        'players', (
            select coalesce(jsonb_agg(
                entry.value || jsonb_build_object('chosen', p.chosen) order by entry.ordinality
            ), '[]'::jsonb)
            from jsonb_array_elements(v.lobby -> 'players') with ordinality as entry
            join public.game_players p on p.user_id = (entry.value ->> 'id')::uuid
        )
    )
    from public.games g cross join lateral (select private.lobby_without_teams(g.id) as lobby) as v
    where g.id = p_game_id
$$;

-- Un camp choisi pour un mode ne vaut rien dans un autre.
create function private.forget_teams() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    update public.game_players set chosen = false where game_id = new.id;
    return null;
end
$$;
create trigger forget_teams after update of mode on public.games
for each row when (new.mode is distinct from old.mode) execute function private.forget_teams();

-- Un tirage ne sert qu'une fois : la manche suivante en demande un nouveau.
create function private.forget_draw() returns trigger
language plpgsql set search_path = '' as $$
begin
    new.drawn_at := null;
    return new;
end
$$;
create trigger forget_draw before update of started_at, mode on public.games
for each row when (new.started_at is distinct from old.started_at or new.mode is distinct from old.mode)
execute function private.forget_draw();

create function public.choose_team(p_role text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.started_at is not null then
        return jsonb_build_object('error', 'already_started');
    elsif v_game.mode <> 'classic' or p_role is null or p_role not in ('hunter', 'fugitive') then
        return jsonb_build_object('error', 'invalid_settings');
    end if;
    update public.game_players set role = p_role, chosen = true where user_id = auth.uid();
    update public.games set drawn_at = null where id = v_game.id;
    return private.publish(v_game.id);
end
$$;

-- Comme avant, et le joueur placé par l'hôte n'a plus à choisir.
create or replace function public.set_player_role(p_player_id uuid, p_role text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    elsif p_role is null or p_role not in ('hunter', 'fugitive') then
        return jsonb_build_object('error', 'invalid_settings');
    end if;
    update public.game_players set role = p_role, chosen = true
    where user_id = p_player_id and game_id = v_game.id;
    update public.games set drawn_at = null where id = v_game.id;
    return private.publish(v_game.id);
end
$$;

-- Un chasseur pour trois fugitifs environ, ou le seul Patient Zéro en mode Infecté. Les téléphones
-- jouent la même animation à partir de drawn_at.
create or replace function public.shuffle_roles() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    elsif v_game.started_at is not null then
        return jsonb_build_object('error', 'already_started');
    elsif v_game.mode = 'hidden' then
        return jsonb_build_object('error', 'invalid_settings');
    end if;
    with drawn as (
        select p.user_id,
               row_number() over (order by random()) as position,
               case when v_game.mode = 'infected' then 1
                    else greatest(1, round(count(*) over () / 4.0)) end as hunters
        from public.game_players p
        where p.game_id = v_game.id
    )
    update public.game_players p
    set role = case when drawn.position <= drawn.hunters then 'hunter' else 'fugitive' end, chosen = true
    from drawn
    where p.user_id = drawn.user_id;
    update public.games set drawn_at = clock_timestamp() where id = v_game.id;
    return private.publish(v_game.id);
end
$$;

-- Comme avant, sauf que le Patient Zéro déjà tiré au salon le reste.
create or replace function public.start_game(p_places jsonb default '[]'::jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_places jsonb := p_places;
    v_lobby jsonb;
    v_ready boolean;
begin
    -- Les autres refus viennent de l'ancienne version, sans rien avoir changé.
    v_ready := v_game.id is not null and v_game.host_id = auth.uid() and v_game.started_at is null
        and v_game.zone is not null;
    if v_ready and v_game.mode = 'hidden' then
        if (select count(*) from public.game_players p where p.game_id = v_game.id) < 3 then
            return jsonb_build_object('error', 'too_few_players');
        end if;
        -- Un chasseur pour trois joueurs, au hasard : personne ne doit pouvoir deviner les rôles au salon.
        with drawn as (
            select p.user_id, row_number() over (order by random()) as position, count(*) over () as players
            from public.game_players p where p.game_id = v_game.id
        )
        update public.game_players p
        set role = case when d.position <= greatest(1, round(d.players / 3.0)) then 'hunter' else 'fugitive' end
        from drawn d where d.user_id = p.user_id;
    end if;
    if v_ready and v_game.mode = 'infected'
        and (select count(*) from public.game_players p where p.game_id = v_game.id) >= 2
    then
        -- S'il a quitté la partie depuis le tirage, ou sans tirage, le hasard décide maintenant.
        if v_game.drawn_at is null or (
            select count(*) from public.game_players p where p.game_id = v_game.id and p.role = 'hunter'
        ) <> 1 then
            update public.game_players p
            set role = case when p.user_id = (
                select q.user_id from public.game_players q where q.game_id = v_game.id order by random() limit 1
            ) then 'hunter' else 'fugitive' end
            where p.game_id = v_game.id;
        end if;
    elsif v_ready and v_game.mode in ('classic', 'hidden')
        and (select count(distinct p.role) from public.game_players p where p.game_id = v_game.id) = 2
    then
        if jsonb_typeof(p_places) is distinct from 'array' then
            return jsonb_build_object('error', 'places_missing');
        elsif jsonb_array_length(p_places) not between v_game.item_count + v_game.mission_count + 3 and 100
            or (select count(distinct place) from jsonb_array_elements(p_places) as place)
                <> jsonb_array_length(p_places)
            or exists (
                select 1 from jsonb_array_elements(p_places) as place
                where case
                    when private.is_valid_point(place) then not private.is_in_zone(v_game.zone, place)
                    else true
                end
            )
        then
            return jsonb_build_object('error', 'places_missing');
        end if;
        v_places := private.place_zones(v_game.id, p_places);
    end if;

    v_lobby := private.start_game(v_places);
    if v_ready and v_lobby ? 'error' then
        -- Rien n'a été lancé : les zones et le tirage au sort ne doivent pas rester.
        raise exception 'Lancement refusé : %', v_lobby ->> 'error';
    end if;
    return v_lobby;
exception when raise_exception then
    return jsonb_build_object('error', coalesce(v_lobby ->> 'error', 'places_missing'));
end
$$;

revoke execute on function
    private.lobby(uuid), private.lobby_without_teams(uuid), private.forget_teams(), private.forget_draw()
    from public, anon, authenticated;
revoke execute on function public.choose_team(text) from public, anon;
grant execute on function public.choose_team(text) to authenticated;
