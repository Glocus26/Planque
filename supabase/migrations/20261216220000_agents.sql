-- Agents : un personnage par joueur, avec une capacité qui se recharge et un ultime par partie.
--
-- Tant qu'un pouvoir agit, les téléphones concernés envoient leur position toutes les quelques secondes
-- (« track » dans get_items, puis report_position). Le serveur seul décide qui est repéré : l'autre camp
-- ne reçoit que des cercles, et une alarme ne dit jamais où est l'intrus ni qu'elle existe.
--
-- Effets : blur (cercle doublé), silence (pas de prochaine révélation), lock (direction du plus proche),
-- radar et scan (un cercle autour de chacun), sensor (alarme ou caméra), spot (tous repérés), confine,
-- band (longue-vue ou drone), offline (ni scan ni capteur), trail (positions passées), bait et show
-- (repéré en courant, au profit de l'équipe), sprint (courir déclenche un scan), drive (repéré à l'arrêt).

alter table public.game_players
    add column agent text check (agent in ('phantom', 'watcher', 'scout', 'rabbit'));
-- Cachée par la course d'un Lapin, jusqu'à la révélation suivante.
alter table public.signatures add column hidden boolean not null default false;

create table public.powers (
    id uuid primary key,
    game_id uuid not null references public.games (id) on delete cascade,
    user_id uuid not null references public.game_players (user_id) on delete cascade,
    role text not null,
    effect text not null,
    -- null pour un effet gagné par un autre pouvoir.
    ultimate boolean,
    lat double precision not null,
    lng double precision not null,
    bearing int,
    reveal int,
    used_at timestamptz not null default clock_timestamp(),
    until_at timestamptz not null,
    -- Capteur découvert par l'autre camp.
    exposed boolean not null default false,
    -- Joueurs pour qui tout est joué.
    done uuid[] not null default '{}',
    -- Selon l'effet : course, plus proche adversaire, dernière position connue de chacun.
    state jsonb not null default '{}'
);
create index powers_game_id_idx on public.powers (game_id);
create index powers_user_id_idx on public.powers (user_id);
alter table public.powers enable row level security;
revoke all on public.powers from anon, authenticated;

create function private.power_effect(p_agent text, p_role text, p_ultimate boolean) returns text
language sql immutable set search_path = '' as $$
    select case p_agent
        when 'phantom' then case when p_role = 'fugitive'
            then case when p_ultimate then 'silence' else 'blur' end
            else case when p_ultimate then 'radar' else 'lock' end end
        when 'watcher' then case when not p_ultimate then 'sensor'
            when p_role = 'fugitive' then 'spot' else 'confine' end
        when 'scout' then case when not p_ultimate then 'band'
            when p_role = 'fugitive' then 'offline' else 'trail' end
        when 'rabbit' then case when p_role = 'fugitive'
            then case when p_ultimate then 'show' else 'bait' end
            else case when p_ultimate then 'drive' else 'sprint' end end
    end
$$;

create function private.power_duration(p_effect text) returns interval
language sql immutable set search_path = '' as $$
    select make_interval(secs => case p_effect
        when 'blur' then 60 when 'lock' then 12 when 'radar' then 15 when 'scan' then 15
        when 'sensor' then 300 when 'spot' then 30 when 'confine' then 45 when 'band' then 12
        when 'offline' then 90 when 'trail' then 15 when 'bait' then 60 when 'show' then 240
        when 'sprint' then 60 when 'drive' then 60 else 0
    end)
$$;

create function private.power_cooldown(p_agent text) returns interval
language sql immutable set search_path = '' as $$
    select make_interval(mins => case p_agent when 'watcher' then 6 when 'rabbit' then 8 else 5 end)
$$;

create function private.is_offline(p_user_id uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.powers w
        where w.user_id = p_user_id and w.effect = 'offline' and w.until_at > clock_timestamp()
    )
$$;

-- Le Grand Show a tenu une minute : les cercles de l'équipe restent agrandis jusqu'à la fin.
create function private.has_show_bonus(p_game_id uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.powers w
        where w.game_id = p_game_id and w.effect = 'show' and (w.state ->> 'ran')::numeric >= 60
    )
$$;

-- Pouvoirs en cours qui attendent les positions de ce joueur : ceux d'en face, ou sa propre course.
create function private.powers_on(p_user_id uuid) returns setof public.powers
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
            when w.effect in ('bait', 'show', 'sprint') then w.user_id = p_user_id
            when w.effect in ('blur', 'silence', 'offline') then false
            else w.role <> p.role and not private.is_offline(p_user_id)
        end
$$;

create function private.track(p_user_id uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
    select case when count(*) > 0 then jsonb_build_object(
        'until', private.epoch_ms(max(w.until_at)),
        'every', min(case w.effect when 'sensor' then 15000 when 'lock' then 4000 else 5000 end),
        'trail', bool_or(w.effect = 'trail')
    ) end
    from private.powers_on(p_user_id) w
$$;

-- Comme avant, ou le Brouillage de Fantom actif à l'heure de la révélation.
create or replace function private.has_wide_circle(p_game_id uuid, p_user_id uuid, p_index int) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1
        from public.mission_wins w join public.missions m on m.id = w.mission_id
        where m.game_id = p_game_id and w.reveal = p_index
            -- La mission publique protège tout le camp, la discrète son auteur.
            and (m.kind = 'public' or w.user_id = p_user_id)
    ) or exists (
        select 1
        from public.powers w join public.games g on g.id = w.game_id
        where w.game_id = p_game_id and w.user_id = p_user_id and w.effect = 'blur'
            and private.release_at(g) + make_interval(mins => p_index * g.reveal_minutes)
                between w.used_at and w.until_at
    )
$$;

-- Comme avant, avec l'agent de chacun et sans les cercles cachés.
create or replace function private.lobby(p_game_id uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
    select jsonb_build_object(
        'id', g.id,
        'code', g.code,
        'host_id', g.host_id,
        'version', g.version,
        'settings', jsonb_build_object(
            'mode', g.mode,
            'duration_minutes', g.duration_minutes,
            'head_start_minutes', g.head_start_minutes,
            'reveal_minutes', g.reveal_minutes,
            'items', g.item_count,
            'missions', g.mission_count
        ),
        'zone', g.zone,
        'started_at', private.epoch_ms(g.started_at),
        'ended_at', private.epoch_ms(g.ended_at),
        'winner', g.winner,
        'team_round', g.team_round,
        -- Les téléphones s'y calent : leur propre horloge peut être fausse.
        'server_time', private.epoch_ms(clock_timestamp()),
        'signatures', (
            select coalesce(jsonb_agg(private.signature_json(s) order by s.user_id), '[]'::jsonb)
            from public.signatures s
            where s.game_id = g.id and not s.hidden
        ),
        'players', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', p.user_id, 'nickname', p.nickname, 'role', p.role, 'ready', p.ready,
                'captured_at', private.epoch_ms(p.captured_at), 'catches', p.catches,
                'agent', p.agent
            ) order by p.joined_at, p.user_id), '[]'::jsonb)
            from public.game_players p
            where p.game_id = g.id
        )
    )
    from public.games g
    where g.id = p_game_id
$$;

alter function private.my_items() rename to my_field;

-- Comme avant, plus le pouvoir du joueur, les capteurs connus et l'envoi de positions attendu.
create function private.my_items() returns jsonb
language sql stable security definer set search_path = '' as $$
    select private.my_field() || case when private.is_out() or g.started_at is null then '{}'::jsonb
    else jsonb_build_object(
        'power', case when p.agent is not null then jsonb_build_object(
            'agent', p.agent,
            'ready_at', private.epoch_ms(greatest(private.release_at(g), (
                select max(w.used_at) + private.power_cooldown(p.agent) from public.powers w
                where w.user_id = p.user_id and w.role = p.role and not w.ultimate
            ))),
            'ultimate_used', exists (
                select 1 from public.powers w where w.user_id = p.user_id and w.role = p.role and w.ultimate
            ),
            'ability_until', (
                select private.epoch_ms(max(w.until_at)) from public.powers w
                where w.user_id = p.user_id and not w.ultimate and w.until_at > clock_timestamp()
            ),
            'ultimate_until', (
                select private.epoch_ms(max(w.until_at)) from public.powers w
                where w.user_id = p.user_id and w.ultimate and w.until_at > clock_timestamp()
            )
        ) end,
        'sensors', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', w.id, 'kind', w.effect, 'ours', w.role = p.role,
                'center', jsonb_build_object('lat', w.lat, 'lng', w.lng),
                'radius', case w.effect when 'confine' then 175 else 200 end,
                'until', private.epoch_ms(w.until_at),
                'closes_at', case w.effect when 'confine' then private.epoch_ms(w.used_at + interval '20 seconds') end
            ) order by w.used_at), '[]'::jsonb)
            from public.powers w
            where w.game_id = g.id and w.until_at > clock_timestamp()
                and (w.effect = 'confine' or (w.effect = 'sensor' and (w.role = p.role or w.exposed)))
        ),
        'track', private.track(p.user_id)
    ) end
    from public.game_players p join public.games g on g.id = p.game_id
    where p.user_id = auth.uid()
$$;

-- Le camp [p_to] voit un cercle autour du joueur qui appelle.
create function private.show_caller(
    p_power public.powers, p_to text, p_lat double precision, p_lng double precision, p_radius int, p_minutes int
) returns void
language plpgsql security definer set search_path = '' as $$
declare
    v_distance double precision := p_radius * 0.85 * sqrt(random());
    v_angle double precision := 2 * pi() * random();
begin
    perform private.tell_team(p_power.game_id, p_to, 'contact', jsonb_build_object(
        'probe', p_power.id,
        'player_id', auth.uid(),
        'minutes_ago', p_minutes,
        'center', jsonb_build_object(
            'lat', p_lat + v_distance * cos(v_angle) / 111320,
            'lng', p_lng + v_distance * sin(v_angle) / (111320 * cos(radians(p_lat)))
        ),
        'radius', p_radius
    ));
end
$$;

-- Effet offert par un autre pouvoir : un scan, ou tous les adversaires repérés.
create function private.grant_effect(p_from public.powers, p_effect text, p_seconds int) returns void
language plpgsql security definer set search_path = '' as $$
begin
    insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at)
    values (
        gen_random_uuid(), p_from.game_id, p_from.user_id, p_from.role, p_effect, p_from.lat, p_from.lng,
        clock_timestamp() + make_interval(secs => p_seconds)
    );
    perform private.tell_team(p_from.game_id, role, 'items', '{}'::jsonb)
    from unnest(array['hunter', 'fugitive']) as role;
end
$$;

-- Bande de 100 m de large qui part de (p_lat, p_lng). [p_margin] l'élargit, pour y chercher des cercles.
create function private.is_in_band(
    p_lat double precision, p_lng double precision, p_bearing int,
    p_to_lat double precision, p_to_lng double precision, p_margin double precision
) returns boolean
language sql immutable set search_path = '' as $$
    select v.east * sin(v.angle) + v.north * cos(v.angle) >= -p_margin
        and abs(v.east * cos(v.angle) - v.north * sin(v.angle)) <= 50 + p_margin
    from (select
        111320 * (p_to_lng - p_lng) * cos(radians(p_lat)) as east,
        111320 * (p_to_lat - p_lat) as north,
        radians(p_bearing) as angle
    ) as v
$$;

-- Fonctions appelées par l'app -----------------------------------------------------------------

create function public.set_agent(p_agent text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.started_at is not null then
        return jsonb_build_object('error', 'already_started');
    elsif p_agent is not null and p_agent not in ('phantom', 'watcher', 'scout', 'rabbit') then
        return jsonb_build_object('error', 'invalid_settings');
    end if;
    update public.game_players set agent = p_agent where user_id = auth.uid();
    return private.publish(v_game.id);
end
$$;

-- [p_id] est choisi par le téléphone, qui reconnaît ainsi les réponses. [p_bearing] : pour la bande.
create function public.use_power(
    p_ultimate boolean, p_id uuid, p_lat double precision, p_lng double precision, p_bearing int default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_player public.game_players;
    v_effect text;
    v_reveal int;
    v_now timestamptz := clock_timestamp();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    select p.* into v_player from public.game_players p where p.user_id = auth.uid();
    v_effect := private.power_effect(v_player.agent, v_player.role, p_ultimate);
    if private.is_out() or v_effect is null or p_ultimate is null or p_id is null
        or v_game.started_at is null or v_now < private.release_at(v_game) or v_now >= private.end_at(v_game)
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or (v_effect = 'band' and (p_bearing is null or p_bearing not between 0 and 359))
        or exists (select 1 from public.powers w where w.id = p_id)
    then
        return private.refuse();
    elsif exists (
        select 1 from public.powers w
        where w.user_id = auth.uid() and w.role = v_player.role and w.ultimate = p_ultimate
            and (p_ultimate or w.used_at > v_now - private.power_cooldown(v_player.agent))
    ) then
        return private.my_items() || jsonb_build_object('error', 'not_ready');
    end if;

    if v_effect = 'silence' then
        v_reveal := private.next_reveal(v_game);
        if not private.has_reveal(v_game, v_reveal) then
            return private.my_items() || jsonb_build_object('error', 'no_reveal_left');
        elsif exists (
            select 1 from public.powers w where w.game_id = v_game.id and w.effect = 'silence' and w.reveal = v_reveal
        ) then
            return private.my_items() || jsonb_build_object('error', 'already_active');
        end if;
    elsif v_effect = 'band' then
        update public.powers w set exposed = true
        where w.game_id = v_game.id and w.effect = 'sensor' and w.role <> v_player.role and w.until_at > v_now
            and private.is_in_band(p_lat, p_lng, p_bearing, w.lat, w.lng, 200);
    end if;

    insert into public.powers (id, game_id, user_id, role, effect, ultimate, lat, lng, bearing, reveal, until_at)
    values (
        p_id, v_game.id, auth.uid(), v_player.role, v_effect, p_ultimate, p_lat, p_lng,
        case v_effect when 'band' then p_bearing end, v_reveal, v_now + private.power_duration(v_effect)
    );
    -- L'équipe voit les capteurs ; ceux d'en face apprennent qu'on attend leur position.
    perform private.tell_team(v_game.id, role, 'items', '{}'::jsonb)
    from unnest(array['hunter', 'fugitive']) as role
    where role = v_player.role or v_effect not in ('blur', 'silence', 'offline', 'bait', 'show', 'sprint');
    return private.my_items();
end
$$;

-- Position d'un joueur concerné par un pouvoir. « spotted » : le camp d'en face vient de le voir.
-- « ran » : secondes ou mètres courus, pour son propre pouvoir.
-- [p_trail] : où il était il y a une, deux et trois minutes, si « track » le demande.
create function public.report_position(
    p_lat double precision, p_lng double precision, p_trail jsonb default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    -- Plus vite que la marche, moins qu'un véhicule.
    c_run_min constant double precision := 2.2;
    c_run_max constant double precision := 12;
    c_still constant double precision := 5;
    v_game public.games := private.lock_my_game();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_other text := case v_role when 'hunter' then 'fugitive' else 'hunter' end;
    v_key text := auth.uid()::text;
    v_now timestamptz := clock_timestamp();
    v_power public.powers;
    v_last jsonb;
    v_meters double precision;
    v_seconds double precision;
    v_running boolean;
    v_ran double precision;
    v_before double precision;
    v_point jsonb;
    v_spotted boolean := false;
    v_progress int;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng)) then
        return jsonb_build_object('track', private.track(auth.uid()), 'spotted', false, 'ran', null);
    end if;

    for v_power in select * from private.powers_on(auth.uid()) loop
        v_meters := private.meters_between(v_power.lat, v_power.lng, p_lat, p_lng);
        if v_power.effect = 'lock' then
            if v_power.state ->> 'nearest' is null or v_power.state ->> 'who' = v_key
                or v_meters < (v_power.state ->> 'nearest')::double precision
            then
                update public.powers set state = jsonb_build_object('nearest', v_meters, 'who', v_key)
                where id = v_power.id;
                perform private.tell_team(v_game.id, v_power.role, 'heading', jsonb_build_object(
                    'probe', v_power.id,
                    'bearing', (round(degrees(atan2(
                        (p_lng - v_power.lng) * cos(radians(v_power.lat)), p_lat - v_power.lat
                    )) / 10)::int * 10 + 360) % 360
                ));
            end if;
        elsif v_power.effect in ('radar', 'scan') then
            perform private.show_caller(
                v_power, v_power.role, p_lat, p_lng, case v_power.effect when 'radar' then 100 else 150 end, null
            );
            update public.powers set done = done || auth.uid() where id = v_power.id;
        elsif v_power.effect = 'trail' then
            if jsonb_typeof(p_trail) = 'array' then
                for v_point in select point from jsonb_array_elements(p_trail) as point limit 3 loop
                    if private.is_valid_point(v_point - 'minutes') and v_point ->> 'minutes' in ('1', '2', '3') then
                        perform private.show_caller(
                            v_power, v_power.role, (v_point ->> 'lat')::double precision,
                            (v_point ->> 'lng')::double precision, 40, (v_point ->> 'minutes')::int
                        );
                    end if;
                end loop;
                update public.powers set done = done || auth.uid() where id = v_power.id;
            end if;
        elsif v_power.effect = 'sensor' then
            if v_meters <= 200 then
                perform private.tell_team(v_game.id, v_power.role, 'alarm', jsonb_build_object('sensor', v_power.id));
            end if;
        elsif v_power.effect = 'spot' then
            perform private.show_caller(v_power, v_power.role, p_lat, p_lng, 40, null);
            v_spotted := true;
        elsif v_power.effect = 'confine' then
            if v_now >= v_power.used_at + interval '20 seconds' then
                v_ran := coalesce((v_power.state ->> v_key)::int, 0);
                if v_ran > 0 or v_meters <= 175 then
                    perform private.show_caller(v_power, v_power.role, p_lat, p_lng, 40, null);
                    v_spotted := true;
                    v_ran := v_ran + 1;
                end if;
                update public.powers
                set state = state || jsonb_build_object(v_key, v_ran),
                    done = case when v_ran in (0, 3) then done || auth.uid() else done end
                where id = v_power.id;
            end if;
        elsif v_power.effect = 'band' then
            if v_power.state ? v_key
                or private.is_in_band(v_power.lat, v_power.lng, v_power.bearing, p_lat, p_lng, 0)
            then
                perform private.show_caller(v_power, v_power.role, p_lat, p_lng, 40, null);
                v_spotted := true;
                update public.powers set state = state || jsonb_build_object(v_key, true) where id = v_power.id;
            else
                update public.powers set done = done || auth.uid() where id = v_power.id;
            end if;
        else
            -- drive, bait, show et sprint comparent avec la position d'avant.
            v_last := v_power.state -> v_key;
            v_seconds := extract(epoch from v_now) - coalesce((v_last ->> 'at')::double precision, 0);
            if v_last is not null and v_seconds < 3 then
                continue;
            end if;
            v_meters := private.meters_between(
                (v_last ->> 'lat')::double precision, (v_last ->> 'lng')::double precision, p_lat, p_lng
            );
            -- Après une coupure, on ne sait pas ce qui s'est passé entre les deux.
            v_running := coalesce(
                v_seconds <= 20 and v_meters / v_seconds between c_run_min and c_run_max, false
            );
            v_before := coalesce((v_power.state ->> 'ran')::double precision, 0);
            v_ran := v_before + case
                when not v_running then 0 when v_power.effect = 'sprint' then v_meters else v_seconds
            end;
            update public.powers
            set state = state || jsonb_build_object(
                v_key, jsonb_build_object('lat', p_lat, 'lng', p_lng, 'at', extract(epoch from v_now))
            ) || case when v_power.effect = 'drive' then '{}'::jsonb else jsonb_build_object('ran', v_ran) end
                || case when v_running and v_power.effect = 'bait'
                    then jsonb_build_object('running_at', extract(epoch from v_now)) else '{}'::jsonb end
            where id = v_power.id;

            if v_power.effect = 'drive' then
                if v_seconds <= 20 and v_meters < c_still then
                    perform private.show_caller(v_power, v_power.role, p_lat, p_lng, 40, null);
                    v_spotted := true;
                end if;
                continue;
            end if;
            v_progress := floor(v_ran)::int;
            if v_running and v_power.effect in ('bait', 'show') then
                perform private.show_caller(v_power, v_other, p_lat, p_lng, 40, null);
                v_spotted := true;
            end if;
            if v_running and v_power.effect = 'bait' then
                update public.signatures set hidden = true where game_id = v_game.id and not hidden;
                if found then
                    perform private.publish(v_game.id);
                end if;
            elsif v_power.effect = 'sprint' and v_ran >= 150 then
                update public.powers set until_at = v_now where id = v_power.id;
                perform private.grant_effect(v_power, 'scan', 15);
            elsif v_power.effect = 'show' then
                if v_before < 30 and v_ran >= 30 then
                    update public.extraction_zones set ruled_out = true
                    where id = (
                        select z.id from public.extraction_zones z
                        where z.game_id = v_game.id and not z.is_real and not z.ruled_out
                        order by random() limit 1
                    );
                    perform private.tell_team(v_game.id, 'fugitive', 'items', '{}'::jsonb);
                end if;
                if v_ran >= 120 then
                    update public.powers set until_at = v_now where id = v_power.id;
                    perform private.grant_effect(v_power, 'spot', 12);
                end if;
            end if;
        end if;
    end loop;
    return jsonb_build_object('track', private.track(auth.uid()), 'spotted', v_spotted, 'ran', v_progress);
end
$$;

-- Comme avant, sauf quand un pouvoir empêche la révélation. Le téléphone n'a alors rien à renvoyer.
create or replace function public.send_signature(
    p_index int, p_lat double precision, p_lng double precision
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game_id uuid := (select p.game_id from public.game_players p where p.user_id = auth.uid());
begin
    if private.is_out() then
        return jsonb_build_object('error', 'invalid_signature');
    elsif private.is_offline(auth.uid()) or exists (
        select 1 from public.powers w
        where w.game_id = v_game_id and (
            (w.effect = 'silence' and w.reveal = p_index)
            or (w.effect = 'bait' and w.until_at > clock_timestamp()
                and (w.state ->> 'running_at')::double precision > extract(epoch from clock_timestamp()) - 15)
        )
    ) then
        return private.lobby(v_game_id);
    end if;
    return private.send_signature(p_index, p_lat, p_lng);
end
$$;

-- Comme avant, plus le bonus du Grand Show.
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
        or (select p.role from public.game_players p where p.user_id = auth.uid()) <> 'fugitive'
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

-- Comme avant, mais un joueur déconnecté n'apparaît à aucun radar. Le contact reste possible.
create or replace function public.answer_probe(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    -- 40 m, plus un peu d'erreur GPS.
    c_range constant double precision := 45;
    c_lifetime constant interval := interval '20 seconds';
    c_window constant interval := interval '60 seconds';
    v_probe public.probes;
    v_code text;
begin
    if private.is_out() then
        return '{}'::jsonb;
    end if;
    select b.* into v_probe
    from public.probes b join public.game_players p on p.game_id = b.game_id and p.role <> b.role
    where b.id = p_id and b.kind = 'touch' and p.user_id = auth.uid();
    if v_probe.id is null and private.is_offline(auth.uid()) then
        return '{}'::jsonb;
    elsif v_probe.id is null then
        return private.answer_probe(p_id, p_lat, p_lng);
    elsif clock_timestamp() > v_probe.created_at + c_lifetime
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or private.meters_between(v_probe.lat, v_probe.lng, p_lat, p_lng) > c_range
    then
        return '{}'::jsonb;
    end if;

    -- Un seul code à la fois par fugitif, même avec plusieurs chasseurs autour.
    select c.code into v_code
    from public.contacts c
    where c.fugitive_id = auth.uid() and c.expires_at > clock_timestamp()
    limit 1;
    insert into public.contacts as c (hunter_id, fugitive_id, game_id, code, expires_at)
    values (
        v_probe.user_id, auth.uid(), v_probe.game_id,
        coalesce(v_code, lpad(floor(random() * 10000)::int::text, 4, '0')), clock_timestamp() + c_window
    )
    on conflict (hunter_id, fugitive_id) do update
    set code = excluded.code, expires_at = excluded.expires_at,
        -- Relancer le contact ne redonne pas d'essais sur le même code.
        attempts = case when c.code = excluded.code then c.attempts else 0 end;
    perform private.tell_team(v_probe.game_id, role, 'touch', jsonb_build_object(
        'hunter_id', v_probe.user_id, 'fugitive_id', auth.uid()
    ))
    from unnest(array['hunter', 'fugitive']) as role;
    return '{}'::jsonb;
end
$$;

-- Automatismes -----------------------------------------------------------------------------------

-- Au lancement, un agent au hasard pour qui n'a pas choisi. Au retour au salon, plus aucun pouvoir.
create function private.prepare_agents() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.started_at is null then
        delete from public.powers where game_id = new.id;
    elsif old.started_at is null then
        update public.game_players
        set agent = (array['phantom', 'watcher', 'scout', 'rabbit'])[1 + floor(random() * 4)::int]
        where game_id = new.id and agent is null;
    end if;
    return null;
end
$$;
create trigger prepare_agents after update of started_at on public.games
for each row when (old.started_at is distinct from new.started_at)
execute function private.prepare_agents();

create function private.end_powers() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    update public.powers set until_at = least(until_at, clock_timestamp()) where user_id = new.user_id;
    return null;
end
$$;
create trigger end_powers after update of captured_at on public.game_players
for each row when (old.captured_at is null and new.captured_at is not null)
execute function private.end_powers();

create function private.show_signature() returns trigger
language plpgsql set search_path = '' as $$
begin
    new.hidden := false;
    return new;
end
$$;
create trigger show_signature before update of reveal_index on public.signatures
for each row execute function private.show_signature();

-- Droits ---------------------------------------------------------------------------------------

revoke execute on function
    private.power_effect(text, text, boolean), private.power_duration(text), private.power_cooldown(text),
    private.is_offline(uuid), private.has_show_bonus(uuid), private.powers_on(uuid), private.track(uuid),
    private.my_field(), private.my_items(), private.grant_effect(public.powers, text, int),
    private.show_caller(public.powers, text, double precision, double precision, int, int),
    private.is_in_band(double precision, double precision, int, double precision, double precision, double precision),
    private.prepare_agents(), private.end_powers(), private.show_signature()
from public, anon, authenticated;
revoke execute on function
    public.set_agent(text), public.use_power(boolean, uuid, double precision, double precision, int),
    public.report_position(double precision, double precision, jsonb)
from public, anon;
grant execute on function
    public.set_agent(text), public.use_power(boolean, uuid, double precision, double precision, int),
    public.report_position(double precision, double precision, jsonb)
to authenticated;
