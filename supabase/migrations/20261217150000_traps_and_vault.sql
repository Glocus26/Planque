-- Deux agents (Artificier.26 et Prank), deux objets de chasseur et deux missions de plus.
--
-- Artificier : « lay » (il court pour tendre un fil), « wire » (le fil), « charge » (ce qu'il laisse une
-- fois franchi), « chain » (l'ultime, qui change fils et charges en « blast »), « mark » (un seul joueur
-- repéré) et « retreat » (un chasseur soufflé, qui doit s'éloigner avant de chercher un contact).
-- Prank : « decoy » (un faux joueur qui marche) et « hack » (écrans brouillés, pour l'œil seulement).

alter table public.game_players drop constraint game_players_agent_check;
alter table public.game_players add constraint game_players_agent_check
    check (agent in ('phantom', 'watcher', 'scout', 'rabbit', 'bomber', 'prank'));
alter table public.items drop constraint items_kind_check;
alter table public.items add constraint items_kind_check
    check (kind in ('talkie', 'radar', 'compass', 'jammer', 'beacon', 'camera', 'wanted'));
alter table public.missions drop constraint missions_kind_check;
alter table public.missions add constraint missions_kind_check check (kind in ('quiet', 'public', 'relay', 'vault'));
alter table public.missions drop constraint missions_challenge_check;
alter table public.missions add constraint missions_challenge_check
    check (challenge in ('sync', 'sequence', 'signal', 'defuse', 'safe'));

-- Objets et missions ---------------------------------------------------------------------------

create function private.is_useful(p_kind text, p_role text) returns boolean
language sql immutable set search_path = '' as $$
    select case p_role when 'hunter' then p_kind <> 'jammer' else p_kind not in ('beacon', 'camera', 'wanted') end
$$;

-- Comme avant, avec les objets de chaque camp et le coffre-fort, qu'un seul camp peut ouvrir.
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
                and not exists (
                    select 1 from public.mission_wins w
                    where w.mission_id = m.id and (m.kind in ('public', 'vault') or w.role = p.role)
                )
        )
    )
    from public.game_players p
    where p.user_id = auth.uid()
$$;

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
                   when position <= 2 then 'talkie'
                   else (array['radar', 'compass', 'jammer', 'beacon', 'camera', 'wanted'])[(position - 3 + v_shift) % 6 + 1]
               end,
               lat, lng
        from drawn
        where position <= p_game.item_count
    ), numbered as (
        select lat, lng, case
                   when position = p_game.item_count + 6 then 'vault'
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
               else (array['sync', 'sequence', 'defuse'])[1 + floor(random() * 3)::int]
           end,
           lat, lng
    from numbered;
end
$$;

create or replace function private.pick_item(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    -- L'app ramasse à 15 m, plus l'erreur annoncée par le GPS.
    c_reach constant double precision := 45;
    v_game public.games := private.lock_my_game();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_item public.items;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    select i.* into v_item from public.items i where i.id = p_id and i.game_id = v_game.id;
    if v_item.id is null
        or v_item.picked_role = v_role
        or not private.is_useful(v_item.kind, v_role)
        or (v_item.kind = 'talkie' and private.has_voice(v_game.id, v_role))
        or clock_timestamp() >= private.release_at(v_game) + make_interval(mins => v_game.duration_minutes)
        -- Les chasseurs attendent leur départ.
        or (v_role = 'hunter' and clock_timestamp() < private.release_at(v_game))
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or private.meters_between(v_item.lat, v_item.lng, p_lat, p_lng) > c_reach
    then
        return private.my_items() || jsonb_build_object('error', 'unavailable');
    end if;

    if v_item.picked_role is not null then
        update public.items set known_gone = true where id = p_id;
    else
        update public.items set picked_by = auth.uid(), picked_role = v_role where id = p_id;
    end if;
    perform private.tell_team(v_game.id, v_role, 'items', '{}'::jsonb);
    return private.my_items()
        || jsonb_build_object(case when v_item.picked_role is null then 'picked' else 'gone' end, v_item.kind);
end
$$;

-- Caméra urbaine : un fugitif qui s'y trouve répond, et seul « quelqu'un est là » est transmis.
alter function private.answer_probe(uuid, double precision, double precision) rename to answer_search;

create function private.answer_probe(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_radius constant double precision := 150;
    v_probe public.probes;
begin
    select b.* into v_probe
    from public.probes b join public.game_players p on p.game_id = b.game_id and p.role <> b.role
    where b.id = p_id and b.kind = 'camera' and p.user_id = auth.uid();
    if v_probe.id is null then
        return private.answer_search(p_id, p_lat, p_lng);
    elsif clock_timestamp() <= v_probe.created_at + interval '20 seconds'
        and private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        and private.meters_between(v_probe.lat, v_probe.lng, p_lat, p_lng) <= c_radius
    then
        perform private.tell_team(v_probe.game_id, v_probe.role, 'watched', jsonb_build_object('probe', p_id));
    end if;
    return '{}'::jsonb;
end
$$;

-- Comme avant, plus l'avis de recherche : un fugitif au hasard est repéré pendant 30 s.
create or replace function public.use_item(
    p_id uuid, p_probe uuid, p_lat double precision, p_lng double precision
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_target uuid;
begin
    if private.is_out() then
        return private.refuse();
    elsif not exists (
        select 1 from public.items i
        where i.id = p_id and i.picked_by = auth.uid() and i.kind = 'wanted' and i.used_at is null
    ) then
        return private.use_item(p_id, p_probe, p_lat, p_lng);
    elsif clock_timestamp() < private.release_at(v_game) or clock_timestamp() >= private.end_at(v_game) then
        return private.refuse();
    end if;
    select p.user_id into v_target
    from public.game_players p
    where p.game_id = v_game.id and p.role = 'fugitive' and p.captured_at is null and not private.is_offline(p.user_id)
    order by random() limit 1;
    if v_target is null then
        return private.refuse();
    end if;
    update public.items set used_at = clock_timestamp() where id = p_id;
    perform private.mark_player(v_game.id, auth.uid(), 'hunter', v_target, 30);
    return private.my_items();
end
$$;

-- Coffre-fort : il sert tout le camp. Les fugitifs apprennent la vraie zone d'extraction (ou, à défaut,
-- protègent leur prochaine révélation) ; les chasseurs voient tous les fugitifs pendant 30 s.
create function private.open_vault(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_mission public.missions;
    v_reveal int;
    v_reward text := 'spot';
begin
    select m.* into v_mission from public.missions m where m.id = p_id and m.game_id = v_game.id;
    if private.is_out()
        or exists (select 1 from public.mission_wins w where w.mission_id = p_id)
        or clock_timestamp() >= private.end_at(v_game)
        or clock_timestamp() < private.release_at(v_game)
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or private.meters_between(v_mission.lat, v_mission.lng, p_lat, p_lng) > 45
    then
        return private.refuse();
    end if;
    if v_role = 'hunter' then
        insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at)
        values (
            gen_random_uuid(), v_game.id, auth.uid(), v_role, 'spot', v_mission.lat, v_mission.lng,
            clock_timestamp() + interval '30 seconds'
        );
    else
        update public.extraction_zones set ruled_out = true
        where game_id = v_game.id and not is_real and not ruled_out;
        v_reward := 'exit';
        if not found then
            v_reward := 'team_wide';
            v_reveal := private.next_reveal(v_game);
        end if;
    end if;
    insert into public.mission_wins (mission_id, role, user_id, reveal) values (p_id, v_role, auth.uid(), v_reveal);
    perform private.tell_team(v_game.id, role, 'mission', jsonb_build_object('won_by', v_role))
    from unnest(array['hunter', 'fugitive']) as role;
    return private.my_items() || jsonb_build_object('reward', v_reward);
end
$$;

create or replace function public.finish_mission(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language sql security definer set search_path = '' as $$
    select case
        when not private.has_reached('missions') then private.refuse()
        when exists (
            select 1 from public.missions m join public.game_players p on p.game_id = m.game_id
            where m.id = p_id and m.kind = 'vault' and p.user_id = auth.uid()
        ) then private.open_vault(p_id, p_lat, p_lng)
        else private.finish_any_mission(p_id, p_lat, p_lng)
    end
$$;

-- Comme avant, et le coffre-fort protège tout le camp comme une mission publique.
create or replace function private.has_wide_circle(p_game_id uuid, p_user_id uuid, p_index int) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1
        from public.mission_wins w join public.missions m on m.id = w.mission_id
        where m.game_id = p_game_id and w.reveal = p_index
            and (m.kind in ('public', 'vault') or w.user_id = p_user_id)
    ) or exists (
        select 1
        from public.powers w join public.games g on g.id = w.game_id
        where w.game_id = p_game_id and w.user_id = p_user_id and w.effect = 'blur'
            and private.release_at(g) + make_interval(mins => p_index * g.reveal_minutes)
                between w.used_at and w.until_at
    )
$$;

-- Pouvoirs ---------------------------------------------------------------------------------------

alter function private.power_effect(text, text, boolean) rename to first_power_effect;
create function private.power_effect(p_agent text, p_role text, p_ultimate boolean) returns text
language sql immutable set search_path = '' as $$
    select case p_agent
        when 'bomber' then case when p_ultimate then 'chain' else 'lay' end
        when 'prank' then case when p_ultimate then 'hack' else 'decoy' end
        else private.first_power_effect(p_agent, p_role, p_ultimate)
    end
$$;

alter function private.power_duration(text) rename to first_power_duration;
create function private.power_duration(p_effect text) returns interval
language sql immutable set search_path = '' as $$
    select case p_effect
        when 'lay' then interval '60 seconds'
        when 'chain' then interval '15 seconds'
        when 'decoy' then interval '60 seconds'
        when 'hack' then interval '45 seconds'
        else private.first_power_duration(p_effect)
    end
$$;

create or replace function private.power_cooldown(p_agent text) returns interval
language sql immutable set search_path = '' as $$
    select make_interval(mins => case p_agent when 'watcher' then 6 when 'rabbit' then 8 when 'bomber' then 6 else 5 end)
$$;

-- L'ancien « report_position » ne connaît pas les nouveaux effets : il ne doit pas les recevoir.
alter function private.powers_on(uuid) rename to all_powers_on;
create function private.powers_on(p_user_id uuid) returns setof public.powers
language sql stable security definer set search_path = '' as $$
    select w.* from private.all_powers_on(p_user_id) w
    where w.effect not in ('lay', 'wire', 'charge', 'chain', 'blast', 'mark', 'retreat', 'decoy', 'hack')
$$;

create function private.traps_on(p_user_id uuid) returns setof public.powers
language sql stable security definer set search_path = '' as $$
    select w.*
    from public.game_players p
    join public.games g on g.id = p.game_id
    join public.powers w on w.game_id = p.game_id
    where p.user_id = p_user_id
        and g.started_at is not null and g.ended_at is null
        and (p.role = 'hunter' or p.captured_at is null)
        and w.until_at > clock_timestamp()
        and not p_user_id = any (w.done)
        and case
            when w.effect = 'lay' then w.user_id = p_user_id
            when w.effect in ('mark', 'retreat') then w.state ->> 'who' = p_user_id::text
            -- Le téléphone de Prank fait marcher son leurre ; ceux d'en face disent s'ils l'ont atteint.
            when w.effect = 'decoy' then w.user_id = p_user_id or w.role <> p.role
            when w.effect in ('wire', 'blast') then w.role <> p.role and not private.is_offline(p_user_id)
            else false
        end
$$;

create or replace function private.track(p_user_id uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
    select case when count(*) > 0 then jsonb_build_object(
        'until', private.epoch_ms(max(w.until_at)),
        'every', min(case w.effect when 'sensor' then 15000 when 'lock' then 4000 else 5000 end),
        'trail', bool_or(w.effect = 'trail')
    ) end
    from (select * from private.powers_on(p_user_id) union all select * from private.traps_on(p_user_id)) w
$$;

-- [p_target] est repéré par le camp [p_role] pendant [p_seconds].
create function private.mark_player(
    p_game_id uuid, p_user_id uuid, p_role text, p_target uuid, p_seconds int
) returns void
language plpgsql security definer set search_path = '' as $$
begin
    insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at, state)
    values (
        gen_random_uuid(), p_game_id, p_user_id, p_role, 'mark', 0, 0,
        clock_timestamp() + make_interval(secs => p_seconds), jsonb_build_object('who', p_target)
    );
    perform private.tell_team(p_game_id, case p_role when 'hunter' then 'fugitive' else 'hunter' end, 'items', '{}'::jsonb);
end
$$;

-- Le trajet de a à b coupe-t-il le fil [p_path] ?
create function private.crosses(
    p_path jsonb, p_a_lat double precision, p_a_lng double precision, p_b_lat double precision, p_b_lng double precision
) returns boolean
language sql immutable set search_path = '' as $$
    with points as (
        select entry.ordinality as n, (entry.value ->> 'lat')::double precision as y,
               (entry.value ->> 'lng')::double precision as x
        from jsonb_array_elements(p_path) with ordinality as entry
    )
    select coalesce(bool_or(
        sign((d.x - c.x) * (p_a_lat - c.y) - (d.y - c.y) * (p_a_lng - c.x))
            * sign((d.x - c.x) * (p_b_lat - c.y) - (d.y - c.y) * (p_b_lng - c.x)) < 0
        and sign((p_b_lng - p_a_lng) * (c.y - p_a_lat) - (p_b_lat - p_a_lat) * (c.x - p_a_lng))
            * sign((p_b_lng - p_a_lng) * (d.y - p_a_lat) - (p_b_lat - p_a_lat) * (d.x - p_a_lng)) < 0
    ), false)
    from points c join points d on d.n = c.n + 1
$$;

-- Où en est le leurre : il part de son point de départ et marche tout droit.
create function private.decoy_at(p_power public.powers) returns jsonb
language sql volatile set search_path = '' as $$
    select jsonb_build_object(
        'lat', p_power.lat + v.meters * cos(radians(p_power.bearing)) / 111320,
        'lng', p_power.lng + v.meters * sin(radians(p_power.bearing)) / (111320 * cos(radians(p_power.lat)))
    )
    from (select 1.2 * extract(epoch from clock_timestamp() - p_power.used_at)::double precision as meters) as v
$$;

create function private.show_decoy(p_power public.powers) returns void
language plpgsql security definer set search_path = '' as $$
declare
    v_at jsonb := private.decoy_at(p_power);
    v_distance double precision := 34 * sqrt(random());
    v_angle double precision := 2 * pi() * random();
begin
    -- Le même message que pour un vrai joueur repéré.
    perform private.tell_team(
        p_power.game_id, case p_power.role when 'hunter' then 'fugitive' else 'hunter' end, 'contact',
        jsonb_build_object(
            'probe', p_power.id, 'player_id', p_power.user_id, 'minutes_ago', null, 'radius', 40,
            'center', jsonb_build_object(
                'lat', (v_at ->> 'lat')::double precision + v_distance * cos(v_angle) / 111320,
                'lng', (v_at ->> 'lng')::double precision
                    + v_distance * sin(v_angle) / (111320 * cos(radians(p_power.lat)))
            )
        )
    );
end
$$;

alter function public.use_power(boolean, uuid, double precision, double precision, int) set schema private;

create function public.use_power(
    p_ultimate boolean, p_id uuid, p_lat double precision, p_lng double precision, p_bearing int default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_player public.game_players;
    v_effect text;
    v_answer jsonb;
    v_power public.powers;
begin
    select p.* into v_player from public.game_players p where p.user_id = auth.uid();
    v_effect := private.power_effect(v_player.agent, v_player.role, p_ultimate);
    if v_effect = 'chain' and not private.is_out() and not exists (
        select 1 from public.powers w
        where w.game_id = v_game.id and w.role = v_player.role and w.effect in ('wire', 'charge')
            and w.until_at > clock_timestamp()
    ) then
        return private.my_items() || jsonb_build_object('error', 'no_trap');
    end if;
    v_answer := private.use_power(p_ultimate, p_id, p_lat, p_lng, p_bearing);
    if v_answer ? 'error' or v_effect is null or v_effect not in ('chain', 'decoy') then
        return v_answer;
    end if;

    if v_effect = 'decoy' then
        update public.powers
        set bearing = floor(random() * 360)::int,
            lat = lat + 50 * cos(v.angle) / 111320,
            lng = lng + 50 * sin(v.angle) / (111320 * cos(radians(lat)))
        from (select 2 * pi() * random() as angle) as v
        where id = p_id
        returning powers.* into v_power;
        perform private.show_decoy(v_power);
    else
        insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at, state)
        select gen_random_uuid(), w.game_id, auth.uid(), w.role, 'blast', w.lat, w.lng,
               clock_timestamp() + interval '27 seconds',
               jsonb_build_object('radius', case w.effect when 'wire' then 80 else 60 end)
        from public.powers w
        where w.game_id = v_game.id and w.role = v_player.role and w.effect in ('wire', 'charge')
            and w.until_at > clock_timestamp();
        update public.powers set until_at = clock_timestamp()
        where game_id = v_game.id and role = v_player.role and effect in ('wire', 'charge')
            and until_at > clock_timestamp();
        perform private.tell_team(v_game.id, role, 'items', '{}'::jsonb)
        from unnest(array['hunter', 'fugitive']) as role;
    end if;
    return private.my_items();
end
$$;

alter function public.report_position(double precision, double precision, jsonb) set schema private;

create function public.report_position(
    p_lat double precision, p_lng double precision, p_trail jsonb default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_run_min constant double precision := 2.2;
    c_run_max constant double precision := 12;
    v_game public.games := private.lock_my_game();
    v_answer jsonb := private.report_position(p_lat, p_lng, p_trail);
    v_key text := auth.uid()::text;
    v_now timestamptz := clock_timestamp();
    v_here jsonb := jsonb_build_object('lat', p_lat, 'lng', p_lng);
    v_power public.powers;
    v_last jsonb;
    v_path jsonb;
    v_middle jsonb;
    v_meters double precision;
    v_seconds double precision;
    v_ran double precision;
    v_spotted boolean := false;
    v_progress int;
begin
    if v_answer ? 'error' or not private.is_valid_point(v_here) then
        return v_answer;
    end if;
    for v_power in select * from private.traps_on(auth.uid()) loop
        v_meters := private.meters_between(v_power.lat, v_power.lng, p_lat, p_lng);
        v_last := v_power.state -> 'last' -> v_key;
        v_seconds := extract(epoch from v_now) - coalesce((v_last ->> 'at')::double precision, 0);
        if v_power.effect in ('lay', 'wire') then
            if v_last is not null and v_seconds < 3 then
                continue;
            end if;
            update public.powers
            set state = state || jsonb_build_object('last', coalesce(state -> 'last', '{}'::jsonb)
                || jsonb_build_object(v_key, v_here || jsonb_build_object('at', extract(epoch from v_now))))
            where id = v_power.id;
        end if;

        if v_power.effect = 'mark' then
            perform private.show_caller(v_power, v_power.role, p_lat, p_lng, 40, null);
            v_spotted := true;
        elsif v_power.effect = 'retreat' then
            if v_meters > 150 then
                update public.powers set until_at = v_now where id = v_power.id;
                perform private.tell_team(v_game.id, 'hunter', 'items', '{}'::jsonb);
            end if;
        elsif v_power.effect = 'decoy' then
            if v_power.user_id = auth.uid() then
                perform private.show_decoy(v_power);
            else
                v_last := private.decoy_at(v_power);
                if private.meters_between(
                    (v_last ->> 'lat')::double precision, (v_last ->> 'lng')::double precision, p_lat, p_lng
                ) <= 40 then
                    update public.powers set until_at = v_now where id = v_power.id;
                    perform private.tell_team(
                        v_game.id, role, 'decoy', jsonb_build_object('player_id', v_power.user_id)
                    )
                    from unnest(array['hunter', 'fugitive']) as role;
                end if;
            end if;
        elsif v_power.effect = 'blast' then
            if v_now < v_power.used_at + interval '15 seconds' then
                continue;
            end if;
            update public.powers set done = done || auth.uid() where id = v_power.id;
            if v_meters > (v_power.state ->> 'radius')::double precision then
                continue;
            elsif v_power.role = 'hunter' then
                perform private.mark_player(v_game.id, v_power.user_id, v_power.role, auth.uid(), 10);
                perform private.show_caller(v_power, v_power.role, p_lat, p_lng, 40, null);
                v_spotted := true;
            else
                insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at, state)
                values (
                    gen_random_uuid(), v_game.id, v_power.user_id, v_power.role, 'retreat', v_power.lat, v_power.lng,
                    v_now + interval '3 minutes', jsonb_build_object('who', v_key)
                );
                perform private.tell_team(v_game.id, 'hunter', 'items', '{}'::jsonb);
            end if;
        elsif v_power.effect = 'wire' then
            -- Après une coupure, on ne sait pas par où le joueur est passé.
            if v_last is not null and v_seconds <= 20 and private.crosses(
                v_power.state -> 'path', (v_last ->> 'lat')::double precision, (v_last ->> 'lng')::double precision,
                p_lat, p_lng
            ) then
                update public.powers set until_at = v_now where id = v_power.id;
                insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at)
                values (
                    gen_random_uuid(), v_game.id, v_power.user_id, v_power.role, 'charge', v_power.lat, v_power.lng,
                    private.end_at(v_game)
                );
                perform private.mark_player(v_game.id, v_power.user_id, v_power.role, auth.uid(), 10);
                perform private.show_caller(v_power, v_power.role, p_lat, p_lng, 40, null);
                perform private.tell_team(v_game.id, v_power.role, 'items', '{}'::jsonb);
                v_spotted := true;
            end if;
        elsif v_power.effect = 'lay' then
            v_ran := coalesce((v_power.state ->> 'ran')::double precision, 0);
            v_path := coalesce(v_power.state -> 'path', '[]'::jsonb);
            v_meters := private.meters_between(
                (v_last ->> 'lat')::double precision, (v_last ->> 'lng')::double precision, p_lat, p_lng
            );
            if v_last is not null and v_seconds <= 20 and v_meters / v_seconds between c_run_min and c_run_max then
                v_ran := v_ran + v_seconds;
                if jsonb_array_length(v_path) = 0 then
                    v_path := jsonb_build_array(v_last - 'at');
                end if;
                v_path := v_path || jsonb_build_array(v_here);
                update public.powers set state = state || jsonb_build_object('ran', v_ran, 'path', v_path)
                where id = v_power.id;
            end if;
            v_progress := floor(v_ran)::int;
            if v_ran >= 20 then
                v_middle := v_path -> (jsonb_array_length(v_path) / 2);
                update public.powers set until_at = v_now where id = v_power.id;
                insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at, state)
                values (
                    gen_random_uuid(), v_game.id, auth.uid(), v_power.role, 'wire',
                    (v_middle ->> 'lat')::double precision, (v_middle ->> 'lng')::double precision,
                    v_now + interval '7 minutes', jsonb_build_object('path', v_path)
                );
                perform private.tell_team(v_game.id, role, 'items', '{}'::jsonb)
                from unnest(array['hunter', 'fugitive']) as role;
            end if;
        end if;
    end loop;
    return v_answer || jsonb_build_object('track', private.track(auth.uid()))
        || case when v_spotted then jsonb_build_object('spotted', true) else '{}'::jsonb end
        || case when v_progress is not null then jsonb_build_object('ran', v_progress) else '{}'::jsonb end;
end
$$;

-- Un chasseur soufflé doit d'abord s'éloigner.
alter function public.start_contact(uuid, double precision, double precision) set schema private;
create function public.start_contact(p_probe uuid, p_lat double precision, p_lng double precision) returns jsonb
language sql security definer set search_path = '' as $$
    select case when exists (
        select 1 from public.powers w
        where w.effect = 'retreat' and w.state ->> 'who' = auth.uid()::text and w.until_at > clock_timestamp()
            and w.game_id = (select p.game_id from public.game_players p where p.user_id = auth.uid())
    ) then private.my_items() || jsonb_build_object('error', 'retreat')
    else private.start_contact(p_probe, p_lat, p_lng) end
$$;

-- Comme avant, plus les pièges connus, les explosions à fuir et le piratage de l'écran.
alter function private.my_items() rename to my_staged_game;
create function private.my_items() returns jsonb
language sql stable security definer set search_path = '' as $$
    select v.everything || case when private.is_out() or g.started_at is null then '{}'::jsonb
    else jsonb_build_object(
        'traps', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', w.id, 'kind', w.effect, 'ours', w.role = p.role,
                'path', case w.effect when 'wire' then w.state -> 'path'
                    else jsonb_build_array(jsonb_build_object('lat', w.lat, 'lng', w.lng)) end
            ) order by w.used_at), '[]'::jsonb)
            from public.powers w
            where w.game_id = g.id and w.until_at > clock_timestamp() and w.effect in ('wire', 'charge')
                -- Le cordon des chasseurs se voit, le fil des fugitifs non.
                and (w.role = p.role or (w.role = 'hunter' and w.effect = 'wire'))
        ),
        'sensors', (v.everything -> 'sensors') || (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', w.id, 'kind', w.effect, 'ours', w.role = p.role,
                'center', jsonb_build_object('lat', w.lat, 'lng', w.lng),
                'radius', case w.effect when 'retreat' then 150 else (w.state ->> 'radius')::int end,
                'until', private.epoch_ms(w.until_at),
                'closes_at', case w.effect when 'blast' then private.epoch_ms(w.used_at + interval '15 seconds') end
            ) order by w.used_at), '[]'::jsonb)
            from public.powers w
            where w.game_id = g.id and w.until_at > clock_timestamp()
                and (w.effect = 'blast' or (w.effect = 'retreat' and w.state ->> 'who' = p.user_id::text))
        ),
        'hacked_until', (
            select private.epoch_ms(max(w.until_at)) from public.powers w
            where w.game_id = g.id and w.role <> p.role and w.effect = 'hack' and w.until_at > clock_timestamp()
        )
    ) end
    from public.game_players p
    join public.games g on g.id = p.game_id
    cross join lateral (select private.my_staged_game() as everything) as v
    where p.user_id = auth.uid()
$$;

create or replace function public.set_agent(p_agent text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.started_at is not null then
        return jsonb_build_object('error', 'already_started');
    elsif p_agent is not null and p_agent not in ('phantom', 'watcher', 'scout', 'rabbit', 'bomber', 'prank') then
        return jsonb_build_object('error', 'invalid_settings');
    end if;
    update public.game_players set agent = p_agent where user_id = auth.uid();
    return private.publish(v_game.id);
end
$$;

create or replace function private.prepare_agents() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.started_at is null then
        delete from public.powers where game_id = new.id;
    elsif old.started_at is null then
        update public.game_players
        set agent = (array['phantom', 'watcher', 'scout', 'rabbit', 'bomber', 'prank'])[1 + floor(random() * 6)::int]
        where game_id = new.id and agent is null;
    end if;
    return null;
end
$$;

-- Une capture met fin aux pouvoirs du joueur, mais ses pièges déjà posés restent.
create or replace function private.end_powers() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    update public.powers set until_at = least(until_at, clock_timestamp())
    where user_id = new.user_id and effect not in ('wire', 'charge', 'blast', 'mark', 'retreat');
    return null;
end
$$;

revoke execute on function
    private.is_useful(text, text), private.answer_search(uuid, double precision, double precision),
    private.answer_probe(uuid, double precision, double precision),
    private.open_vault(uuid, double precision, double precision),
    private.first_power_effect(text, text, boolean), private.power_effect(text, text, boolean),
    private.first_power_duration(text), private.power_duration(text),
    private.all_powers_on(uuid), private.powers_on(uuid), private.traps_on(uuid),
    private.mark_player(uuid, uuid, text, uuid, int),
    private.crosses(jsonb, double precision, double precision, double precision, double precision),
    private.decoy_at(public.powers), private.show_decoy(public.powers),
    private.use_power(boolean, uuid, double precision, double precision, int),
    private.report_position(double precision, double precision, jsonb),
    private.start_contact(uuid, double precision, double precision),
    private.my_staged_game(), private.my_items()
from public, anon, authenticated;
revoke execute on function
    public.use_power(boolean, uuid, double precision, double precision, int),
    public.report_position(double precision, double precision, jsonb),
    public.start_contact(uuid, double precision, double precision)
from public, anon;
grant execute on function
    public.use_power(boolean, uuid, double precision, double precision, int),
    public.report_position(double precision, double precision, jsonb),
    public.start_contact(uuid, double precision, double precision)
to authenticated;
