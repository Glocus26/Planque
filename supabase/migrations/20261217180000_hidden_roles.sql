-- Mode Rôle caché et ses deux objets, mission Alibi des fugitifs et Checkpoint des chasseurs.
--
-- En Rôle caché, le camp des autres n'est jamais envoyé avant la fin : ni dans la partie, ni dans les
-- messages. Les révélations montrent tout le monde, sans dire qui est qui. Chacun lit son propre rôle avec
-- get_lobby (« own_role »), la seule réponse qui n'est pas diffusée aux autres. Les conditions de victoire
-- sont celles du mode Classique.

alter table public.games drop constraint games_mode_check;
alter table public.games add constraint games_mode_check check (mode in ('classic', 'infected', 'hidden'));
alter table public.games alter column mission_count set default 8;
alter table public.items drop constraint items_kind_check;
alter table public.items add constraint items_kind_check check (
    kind in ('talkie', 'radar', 'compass', 'jammer', 'beacon', 'camera', 'wanted', 'flare', 'rally')
);
alter table public.missions drop constraint missions_kind_check;
alter table public.missions add constraint missions_kind_check
    check (kind in ('quiet', 'public', 'relay', 'vault', 'patrol'));
alter table public.missions drop constraint missions_challenge_check;
alter table public.missions add constraint missions_challenge_check
    check (challenge in ('sync', 'sequence', 'signal', 'defuse', 'safe', 'alibi', 'checkpoint'));

-- Rôle caché -----------------------------------------------------------------------------------

create function private.hides_roles(p_game public.games) returns boolean
language sql volatile set search_path = '' as $$
    select p_game.mode = 'hidden' and p_game.started_at is not null and p_game.ended_at is null
        and coalesce(p_game.paused_at, clock_timestamp()) < private.end_at(p_game)
$$;

alter function private.lobby(uuid) rename to lobby_with_roles;

-- Le rôle d'un capturé n'est plus un secret. Les captures désigneraient leur auteur.
create function private.lobby(p_game_id uuid) returns jsonb
language sql volatile security definer set search_path = '' as $$
    select case when private.hides_roles(g) then v.lobby || jsonb_build_object('players', (
        select coalesce(jsonb_agg(case
            when entry.value ->> 'captured_at' is null
                then entry.value || jsonb_build_object('role', null, 'catches', 0)
            else entry.value
        end order by entry.ordinality), '[]'::jsonb)
        from jsonb_array_elements(v.lobby -> 'players') with ordinality as entry
    )) else v.lobby end
    from public.games g cross join lateral (select private.lobby_with_roles(g.id) as lobby) as v
    where g.id = p_game_id
$$;

alter function public.get_lobby() set schema private;
create function public.get_lobby() returns jsonb
language sql volatile security definer set search_path = '' as $$
    select private.get_lobby() || coalesce((
        select jsonb_build_object('own_role', p.role) from public.game_players p where p.user_id = auth.uid()
    ), '{}'::jsonb)
$$;

-- Les noms désigneraient un adversaire.
create or replace function private.tell_team(p_game_id uuid, p_role text, p_event text, p_payload jsonb) returns void
language sql security definer set search_path = '' as $$
    select realtime.send(
        case when g.mode = 'hidden' and p_event in ('contact', 'touch', 'decoy')
            then p_payload - 'player_id' - 'hunter_id' - 'fugitive_id' else p_payload end,
        p_event, 'team:' || g.id || ':' || g.team_round || ':' || p_role, true
    )
    from public.games g
    where g.id = p_game_id
$$;

-- Comme avant, mais un vocal d'équipe trahirait les rôles.
alter function private.has_voice(uuid, text) rename to found_talkie;
create function private.has_voice(p_game_id uuid, p_role text) returns boolean
language sql stable security definer set search_path = '' as $$
    select private.found_talkie(p_game_id, p_role)
        and not exists (select 1 from public.games g where g.id = p_game_id and g.mode = 'hidden')
$$;

-- Comme avant, mais en Rôle caché tout le monde apparaît.
create or replace function private.send_signature(p_index int, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_radius int := 150;
    c_meters_per_degree constant double precision := 111320;
    -- Les téléphones peuvent être un peu en avance sur le serveur.
    c_tolerance constant interval := interval '3 seconds';
    v_game public.games := private.lock_my_game();
    v_release timestamptz;
    v_distance double precision;
    v_angle double precision := 2 * pi() * random();
    v_signature public.signatures;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif p_index is null or p_index < 1
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
    then
        return jsonb_build_object('error', 'invalid_signature');
    end if;

    v_release := v_game.started_at + make_interval(mins => v_game.head_start_minutes);
    if v_game.started_at is null
        or (v_game.mode <> 'hidden'
            and (select p.role from public.game_players p where p.user_id = auth.uid()) <> 'fugitive')
        or p_index * v_game.reveal_minutes >= v_game.duration_minutes
        or clock_timestamp() + c_tolerance < v_release + make_interval(mins => p_index * v_game.reveal_minutes)
        or clock_timestamp() >= v_release
            + make_interval(mins => least((p_index + 1) * v_game.reveal_minutes, v_game.duration_minutes))
    then
        return jsonb_build_object('error', 'invalid_signature');
    end if;

    if exists (
        select 1 from public.items i
        where i.game_id = v_game.id and i.kind = 'beacon' and i.used_reveal = p_index
    ) then
        v_radius := v_radius / 2;
    end if;
    if private.has_wide_circle(v_game.id, auth.uid(), p_index) then
        v_radius := v_radius * 2;
    end if;
    if private.has_show_bonus(v_game.id) then
        v_radius := v_radius * 3 / 2;
    end if;
    if exists (
        select 1 from public.items i
        where i.picked_by = auth.uid() and i.kind = 'jammer' and i.used_reveal = p_index
    ) then
        -- Assez loin pour que le cercle ne contienne plus le fugitif.
        v_distance := greatest(300, v_radius * 2) + 150 * random();
    else
        v_distance := v_radius * 0.85 * sqrt(random());
    end if;

    insert into public.signatures as s (user_id, game_id, reveal_index, lat, lng, radius)
    values (
        auth.uid(), v_game.id, p_index,
        p_lat + v_distance * cos(v_angle) / c_meters_per_degree,
        p_lng + v_distance * sin(v_angle) / (c_meters_per_degree * cos(radians(p_lat))),
        v_radius
    )
    -- Un second envoi pour la même révélation donnerait un autre cercle : leur recoupement trahirait
    -- la position. Seul le premier compte.
    on conflict (user_id) do update
    set game_id = excluded.game_id, reveal_index = excluded.reveal_index,
        lat = excluded.lat, lng = excluded.lng, radius = excluded.radius
    where s.reveal_index < excluded.reveal_index or s.game_id <> excluded.game_id
    returning * into v_signature;

    if v_signature.user_id is not null then
        perform realtime.send(
            private.signature_json(v_signature), 'signature', 'game:' || v_game.id, true
        );
    end if;
    return private.lobby(v_game.id);
end
$$;

-- Comme avant, avec le tirage des rôles cachés.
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
        -- Le Patient Zéro est tiré au sort : les rôles du salon ne comptent pas.
        update public.game_players p
        set role = case when p.user_id = (
            select q.user_id from public.game_players q where q.game_id = v_game.id order by random() limit 1
        ) then 'hunter' else 'fugitive' end
        where p.game_id = v_game.id;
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

-- Comme avant, avec les nouveaux objets et missions.
create or replace function private.place_items(p_game public.games, p_places jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare
    -- Quand le nombre ne tombe pas juste, l'objet en plus change d'une partie à l'autre.
    v_shift int := floor(random() * 6);
begin
    with drawn as materialized (
        select (place ->> 'lat')::double precision as lat, (place ->> 'lng')::double precision as lng,
               (row_number() over (order by random()))::int as position
        from jsonb_array_elements(p_places) as place
    ), placed as (
        insert into public.items (game_id, kind, lat, lng)
        select p_game.id,
               case
                   when position <= 2 and p_game.mode = 'hidden' then (array['flare', 'rally'])[position]
                   when position <= 2 then 'talkie'
                   else (array['radar', 'compass', 'jammer', 'beacon', 'camera', 'wanted'])[(position - 3 + v_shift) % 6 + 1]
               end,
               lat, lng
        from drawn
        where position <= p_game.item_count
    ), numbered as (
        select lat, lng, case
                   when position = p_game.item_count + 6 then 'vault'
                   when position = p_game.item_count + 7 then 'patrol'
                   else (array['quiet', 'public', 'relay'])[(position - p_game.item_count - 1) % 3 + 1]
               end as kind
        from drawn
        where position > p_game.item_count and position <= p_game.item_count + p_game.mission_count
    )
    insert into public.missions (game_id, kind, challenge, lat, lng)
    select p_game.id, kind,
           case kind
               when 'relay' then 'signal'
               when 'vault' then 'safe'
               when 'patrol' then 'checkpoint'
               when 'quiet' then (array['sync', 'sequence', 'defuse', 'alibi'])[1 + floor(random() * 4)::int]
               else (array['sync', 'sequence', 'defuse'])[1 + floor(random() * 3)::int]
           end,
           lat, lng
    from numbered;
end
$$;

create or replace function private.my_objects() returns jsonb
language sql stable security definer set search_path = '' as $$
    select jsonb_build_object(
        'voice', private.has_voice(p.game_id, p.role),
        'items', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', i.id, 'kind', i.kind, 'mine', i.picked_by is not distinct from p.user_id,
                'center', jsonb_build_object('lat', i.lat, 'lng', i.lng)
            ) order by i.id), '[]'::jsonb)
            from public.items i
            where i.game_id = p.game_id
                and case
                    when i.picked_by = p.user_id then i.used_at is null and i.kind <> 'talkie'
                    else i.picked_role is distinct from p.role
                        and not i.known_gone
                        and private.is_useful(i.kind, p.role)
                        and not (i.kind = 'talkie' and private.has_voice(p.game_id, p.role))
                end
        ),
        'missions', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', m.id, 'kind', m.kind, 'challenge', m.challenge,
                'center', jsonb_build_object('lat', m.lat, 'lng', m.lng)
            ) order by m.id), '[]'::jsonb)
            from public.missions m
            where m.game_id = p.game_id
                and (m.kind <> 'quiet' or p.role = 'fugitive')
                and (m.kind <> 'patrol' or p.role = 'hunter')
                and not exists (
                    select 1 from public.mission_wins w
                    where w.mission_id = m.id and (m.kind in ('public', 'vault') or w.role = p.role)
                )
        )
    )
    from public.game_players p
    where p.user_id = auth.uid()
$$;

-- En Rôle caché, la radio dit à celui qui l'allume si le joueur tout près est un allié. Un chasseur qui
-- tombe sur un fugitif peut alors le capturer, comme d'habitude.
alter function public.start_contact(uuid, double precision, double precision) rename to look_for_contact;
alter function public.look_for_contact(uuid, double precision, double precision) set schema private;
create function public.start_contact(p_probe uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
begin
    if v_game.mode is distinct from 'hidden' then
        return private.look_for_contact(p_probe, p_lat, p_lng);
    elsif private.is_out()
        or v_game.started_at is null
        or clock_timestamp() < private.release_at(v_game)
        or clock_timestamp() >= private.end_at(v_game)
        or p_probe is null
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or exists (
            select 1 from public.probes b
            where b.user_id = auth.uid() and b.kind = 'radio'
                and b.created_at > clock_timestamp() - interval '10 seconds'
        )
    then
        return private.refuse();
    elsif exists (
        select 1 from public.powers w
        where w.game_id = v_game.id and w.effect = 'retreat' and w.state ->> 'who' = auth.uid()::text
            and w.until_at > clock_timestamp()
    ) then
        return private.my_items() || jsonb_build_object('error', 'retreat');
    end if;
    insert into public.probes (id, game_id, user_id, role, kind, lat, lng)
    values (p_probe, v_game.id, auth.uid(), v_role, 'radio', p_lat, p_lng);
    perform private.tell_team(v_game.id, role, 'probe', jsonb_build_object('id', p_probe))
    from unnest(array['hunter', 'fugitive']) as role;
    return private.my_items();
end
$$;

alter function public.answer_probe(uuid, double precision, double precision) rename to answer_opponent;
alter function public.answer_opponent(uuid, double precision, double precision) set schema private;
create function public.answer_probe(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_range constant double precision := 45;
    c_flare constant double precision := 150;
    v_game public.games := private.lock_my_game();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_probe public.probes;
    v_code text;
    v_distance double precision := 34 * sqrt(random());
    v_angle double precision := 2 * pi() * random();
begin
    select b.* into v_probe
    from public.probes b
    where b.id = p_id and b.kind in ('radio', 'flare') and b.game_id = v_game.id
    for update;
    if v_probe.id is null then
        return private.answer_opponent(p_id, p_lat, p_lng);
    elsif private.is_out() or auth.uid() = any (v_probe.answered)
        or clock_timestamp() > v_probe.created_at + interval '20 seconds'
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or private.meters_between(v_probe.lat, v_probe.lng, p_lat, p_lng)
            > (case v_probe.kind when 'flare' then c_flare else c_range end)
        or (v_probe.kind = 'radio' and v_probe.user_id = auth.uid())
    then
        return '{}'::jsonb;
    end if;
    update public.probes set answered = answered || auth.uid() where id = p_id;

    if v_probe.kind = 'flare' then
        -- Une fusée éclaire tout le monde, et pour tout le monde.
        perform private.tell_team(v_game.id, role, 'flare', jsonb_build_object(
            'player_id', auth.uid(), 'role', v_role, 'radius', 40,
            'center', jsonb_build_object(
                'lat', p_lat + v_distance * cos(v_angle) / 111320,
                'lng', p_lng + v_distance * sin(v_angle) / (111320 * cos(radians(p_lat)))
            )
        ))
        from unnest(array['hunter', 'fugitive']) as role;
        return '{}'::jsonb;
    end if;

    perform private.tell_team(v_game.id, v_probe.role, 'radio', jsonb_build_object(
        'probe', p_id, 'player_id', auth.uid(), 'ally', v_probe.role = v_role
    ));
    if v_probe.role = 'hunter' and v_role = 'fugitive' then
        select c.code into v_code
        from public.contacts c
        where c.fugitive_id = auth.uid() and c.expires_at > clock_timestamp()
        limit 1;
        insert into public.contacts as c (hunter_id, fugitive_id, game_id, code, expires_at)
        values (
            v_probe.user_id, auth.uid(), v_game.id,
            coalesce(v_code, lpad(floor(random() * 10000)::int::text, 4, '0')),
            clock_timestamp() + interval '60 seconds'
        )
        on conflict (hunter_id, fugitive_id) do update
        set code = excluded.code, expires_at = excluded.expires_at,
            attempts = case when c.code = excluded.code then c.attempts else 0 end;
        perform private.tell_team(v_game.id, role, 'touch', '{}'::jsonb)
        from unnest(array['hunter', 'fugitive']) as role;
    end if;
    return '{}'::jsonb;
end
$$;

-- Comme avant, plus la fusée et le point de ralliement.
alter function public.use_item(uuid, uuid, double precision, double precision) rename to use_camp_item;
alter function public.use_camp_item(uuid, uuid, double precision, double precision) set schema private;
create function public.use_item(
    p_id uuid, p_probe uuid, p_lat double precision, p_lng double precision
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_kind text := (
        select i.kind from public.items i
        where i.id = p_id and i.picked_by = auth.uid() and i.used_at is null and i.kind in ('flare', 'rally')
    );
begin
    if v_kind is null then
        return private.use_camp_item(p_id, p_probe, p_lat, p_lng);
    elsif private.is_out() or p_probe is null
        or clock_timestamp() < private.release_at(v_game) or clock_timestamp() >= private.end_at(v_game)
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
    then
        return private.refuse();
    end if;
    update public.items set used_at = clock_timestamp() where id = p_id;
    if v_kind = 'flare' then
        insert into public.probes (id, game_id, user_id, role, kind, lat, lng)
        values (p_probe, v_game.id, auth.uid(), v_role, 'flare', p_lat, p_lng);
        perform private.tell_team(v_game.id, role, 'probe', jsonb_build_object('id', p_probe))
        from unnest(array['hunter', 'fugitive']) as role;
    else
        insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at)
        values (
            p_probe, v_game.id, auth.uid(), v_role, 'rally', p_lat, p_lng, clock_timestamp() + interval '5 minutes'
        );
        perform private.tell_team(v_game.id, v_role, 'items', '{}'::jsonb);
    end if;
    return private.my_items();
end
$$;

create or replace function private.powers_on(p_user_id uuid) returns setof public.powers
language sql stable security definer set search_path = '' as $$
    select w.* from private.all_powers_on(p_user_id) w
    where w.effect not in ('lay', 'wire', 'charge', 'chain', 'blast', 'mark', 'retreat', 'decoy', 'hack', 'rally')
$$;

alter function private.my_items() rename to my_trapped_game;
create function private.my_items() returns jsonb
language sql stable security definer set search_path = '' as $$
    select v.everything || case when private.is_out() or g.started_at is null then '{}'::jsonb
    else jsonb_build_object('sensors', (v.everything -> 'sensors') || (
        select coalesce(jsonb_agg(jsonb_build_object(
            'id', w.id, 'kind', w.effect, 'ours', true, 'radius', 30, 'closes_at', null,
            'center', jsonb_build_object('lat', w.lat, 'lng', w.lng), 'until', private.epoch_ms(w.until_at)
        ) order by w.used_at), '[]'::jsonb)
        from public.powers w
        where w.game_id = g.id and w.effect = 'rally' and w.role = p.role and w.until_at > clock_timestamp()
    )) end
    from public.game_players p
    join public.games g on g.id = p.game_id
    cross join lateral (select private.my_trapped_game() as everything) as v
    where p.user_id = auth.uid()
$$;

-- Missions -------------------------------------------------------------------------------------

create or replace function public.finish_mission(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_kind text := (
        select m.kind from public.missions m join public.game_players p on p.game_id = m.game_id
        where m.id = p_id and p.user_id = auth.uid()
    );
begin
    if not private.has_reached('missions') or (v_kind = 'patrol' and not exists (
        select 1 from public.game_players p where p.user_id = auth.uid() and p.role = 'hunter'
    )) then
        return private.refuse();
    elsif v_kind = 'vault' then
        return private.open_vault(p_id, p_lat, p_lng);
    end if;
    return private.finish_any_mission(p_id, p_lat, p_lng);
end
$$;

-- Se contredire devant l'inspecteur se paie : repéré 10 s. Le téléphone le déclare lui-même, comme une
-- réussite. Les autres missions ratées n'ont pas de suite.
create function public.fail_mission(p_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif not private.is_out() and private.has_reached('missions') and clock_timestamp() < private.end_at(v_game)
        and exists (
            select 1 from public.missions m join public.game_players p on p.game_id = m.game_id
            where m.id = p_id and m.challenge = 'alibi' and p.user_id = auth.uid() and p.role = 'fugitive'
        )
    then
        perform private.mark_player(v_game.id, auth.uid(), 'hunter', auth.uid(), 10);
    end if;
    return private.my_items();
end
$$;

revoke execute on function
    private.hides_roles(public.games), private.lobby_with_roles(uuid), private.lobby(uuid), private.get_lobby(),
    private.found_talkie(uuid, text), private.has_voice(uuid, text),
    private.look_for_contact(uuid, double precision, double precision),
    private.answer_opponent(uuid, double precision, double precision),
    private.use_camp_item(uuid, uuid, double precision, double precision),
    private.my_trapped_game(), private.my_items()
from public, anon, authenticated;
revoke execute on function
    public.get_lobby(), public.start_contact(uuid, double precision, double precision),
    public.answer_probe(uuid, double precision, double precision),
    public.use_item(uuid, uuid, double precision, double precision), public.fail_mission(uuid)
from public, anon;
grant execute on function
    public.get_lobby(), public.start_contact(uuid, double precision, double precision),
    public.answer_probe(uuid, double precision, double precision),
    public.use_item(uuid, uuid, double precision, double precision), public.fail_mission(uuid)
to authenticated;
