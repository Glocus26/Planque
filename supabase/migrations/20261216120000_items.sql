-- Objets à ramasser pendant la partie.
--
-- Le téléphone de l'hôte propose des endroits accessibles à pied, lus dans sa carte ; le serveur tire
-- au sort ce qu'il y met. Un camp n'apprend jamais un ramassage de l'autre avant d'être sur place :
-- voir un objet disparaître donnerait la position exacte de celui qui vient de le prendre.

alter table public.games add column item_count int not null default 12 check (item_count between 0 and 30);

create table public.items (
    id uuid primary key default gen_random_uuid(),
    game_id uuid not null references public.games (id) on delete cascade,
    kind text not null check (kind in ('talkie', 'radar', 'compass', 'jammer', 'beacon')),
    lat double precision not null,
    lng double precision not null,
    -- Si le joueur quitte la partie, l'objet est perdu mais le talkie reste acquis à son camp.
    picked_by uuid references public.game_players (user_id) on delete set null,
    picked_role text,
    -- L'autre camp est passé et a trouvé l'endroit vide.
    known_gone boolean not null default false,
    used_at timestamptz,
    -- Brouilleur et balise : la révélation qu'ils modifient.
    used_reveal int
);
create index items_game_id_idx on public.items (game_id);
create index items_picked_by_idx on public.items (picked_by);

-- Radar ou boussole en cours. Les téléphones adverses répondent avec leur position, qui n'est ni
-- gardée ni transmise telle quelle.
create table public.probes (
    id uuid primary key,
    game_id uuid not null references public.games (id) on delete cascade,
    user_id uuid not null references public.game_players (user_id) on delete cascade,
    role text not null,
    kind text not null,
    lat double precision not null,
    lng double precision not null,
    nearest double precision,
    answered uuid[] not null default '{}',
    created_at timestamptz not null default clock_timestamp()
);
create index probes_game_id_idx on public.probes (game_id);
create index probes_user_id_idx on public.probes (user_id);

alter table public.items enable row level security;
alter table public.probes enable row level security;
revoke all on public.items, public.probes from anon, authenticated;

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
            'items', g.item_count
        ),
        'zone', g.zone,
        'started_at', private.epoch_ms(g.started_at),
        -- Les téléphones s'y calent : leur propre horloge peut être fausse.
        'server_time', private.epoch_ms(clock_timestamp()),
        'signatures', (
            select coalesce(jsonb_agg(private.signature_json(s) order by s.user_id), '[]'::jsonb)
            from public.signatures s
            where s.game_id = g.id
        ),
        'players', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', p.user_id, 'nickname', p.nickname, 'role', p.role, 'ready', p.ready
            ) order by p.joined_at, p.user_id), '[]'::jsonb)
            from public.game_players p
            where p.game_id = g.id
        )
    )
    from public.games g
    where g.id = p_game_id
$$;

-- Fonctions internes ---------------------------------------------------------------------------

create function private.meters_between(
    p_lat1 double precision, p_lng1 double precision, p_lat2 double precision, p_lng2 double precision
) returns double precision
language sql immutable set search_path = '' as $$
    select 111320 * sqrt((p_lat2 - p_lat1) ^ 2 + ((p_lng2 - p_lng1) * cos(radians(p_lat1))) ^ 2)
$$;

create function private.is_in_zone(p_zone jsonb, p_point jsonb) returns boolean
language plpgsql immutable set search_path = '' as $$
declare
    v_lat double precision := (p_point ->> 'lat')::double precision;
    v_lng double precision := (p_point ->> 'lng')::double precision;
begin
    if p_zone ->> 'type' = 'circle' then
        return private.meters_between(
            (p_zone #>> '{center,lat}')::double precision, (p_zone #>> '{center,lng}')::double precision,
            v_lat, v_lng
        ) <= (p_zone ->> 'radius')::double precision * 1.02;
    end if;
    -- Le tracé exact est vérifié par l'app ; ici, seulement le rectangle qui l'entoure.
    return (
        select v_lat between min((point ->> 'lat')::double precision) and max((point ->> 'lat')::double precision)
            and v_lng between min((point ->> 'lng')::double precision) and max((point ->> 'lng')::double precision)
        from jsonb_array_elements(p_zone -> 'points') as point
    );
end
$$;

-- Le talkie ouvre le vocal à tout le camp. Dans une partie sans talkie, il est ouvert d'office.
create function private.has_voice(p_game_id uuid, p_role text) returns boolean
language sql stable security definer set search_path = '' as $$
    select coalesce(bool_or(i.picked_role is not distinct from p_role), true)
    from public.items i
    where i.game_id = p_game_id and i.kind = 'talkie'
$$;

create function private.release_at(p_game public.games) returns timestamptz
language sql immutable set search_path = '' as $$
    select p_game.started_at + make_interval(mins => p_game.head_start_minutes)
$$;

-- Ce que l'appelant a le droit de savoir : les objets utiles à son camp, et ceux qu'il porte.
create function private.my_items() returns jsonb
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
                        and i.kind <> case p.role when 'hunter' then 'jammer' else 'beacon' end
                        and not (i.kind = 'talkie' and private.has_voice(p.game_id, p.role))
                end
        )
    )
    from public.game_players p
    where p.user_id = auth.uid()
$$;

create function private.tell_team(p_game_id uuid, p_role text, p_event text, p_payload jsonb) returns void
language sql security definer set search_path = '' as $$
    select realtime.send(p_payload, p_event, 'team:' || p_game_id || ':' || p_role, true)
$$;

-- Pose les objets : d'abord un talkie par camp, puis les autres à parts égales.
create function private.place_items(p_game public.games, p_places jsonb) returns void
language plpgsql security definer set search_path = '' as $$
declare
    -- Quand le nombre ne tombe pas juste, l'objet en plus change d'une partie à l'autre.
    v_shift int := floor(random() * 4);
begin
    insert into public.items (game_id, kind, lat, lng)
    select p_game.id,
           case
               when drawn.position <= 2 then 'talkie'
               else (array['radar', 'compass', 'jammer', 'beacon'])[(drawn.position - 3 + v_shift) % 4 + 1]
           end,
           (drawn.place ->> 'lat')::double precision, (drawn.place ->> 'lng')::double precision
    from (
        select place, (row_number() over (order by random()))::int as position
        from jsonb_array_elements(p_places) as place
    ) as drawn
    where drawn.position <= p_game.item_count;
end
$$;

-- Fonctions appelées par l'app -----------------------------------------------------------------

drop function public.update_game_settings(text, int, int, int);
create function public.update_game_settings(
    p_mode text, p_duration_minutes int, p_head_start_minutes int, p_reveal_minutes int,
    p_items int default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    end if;
    begin
        update public.games
        set mode = p_mode,
            duration_minutes = p_duration_minutes,
            head_start_minutes = p_head_start_minutes,
            reveal_minutes = p_reveal_minutes,
            item_count = coalesce(p_items, item_count)
        where id = v_game.id;
    exception when check_violation or not_null_violation then
        return jsonb_build_object('error', 'invalid_settings');
    end;
    return private.publish(v_game.id);
end
$$;

drop function public.start_game();
create function public.start_game(p_places jsonb default '[]'::jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_max_places constant int := 100;
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    elsif v_game.started_at is not null then
        return private.lobby(v_game.id);
    elsif v_game.zone is null then
        return jsonb_build_object('error', 'zone_missing');
    elsif (select count(distinct p.role) from public.game_players p where p.game_id = v_game.id) < 2 then
        return jsonb_build_object('error', 'roles_missing');
    end if;

    if v_game.item_count > 0 then
        if jsonb_typeof(p_places) is distinct from 'array' then
            return jsonb_build_object('error', 'places_missing');
        elsif jsonb_array_length(p_places) not between v_game.item_count and c_max_places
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
        perform private.place_items(v_game, p_places);
    end if;
    update public.games set started_at = clock_timestamp() where id = v_game.id;
    return private.publish(v_game.id);
end
$$;

create or replace function public.stop_game() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    end if;
    update public.games set started_at = null where id = v_game.id;
    update public.game_players set ready = false where game_id = v_game.id;
    delete from public.signatures where game_id = v_game.id;
    delete from public.items where game_id = v_game.id;
    delete from public.probes where game_id = v_game.id;
    return private.publish(v_game.id);
end
$$;

create function public.get_items() returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(private.my_items(), jsonb_build_object('error', 'not_in_game'))
$$;

-- « picked » : l'objet ramassé. « gone » : l'autre camp était passé avant.
create function public.pick_item(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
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
        or v_item.kind = (case v_role when 'hunter' then 'jammer' else 'beacon' end)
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

-- [p_probe] est choisi par le téléphone, qui reconnaît ainsi les réponses à sa boussole.
create function public.use_item(
    p_id uuid, p_probe uuid, p_lat double precision, p_lng double precision
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_item public.items;
    v_reveal int;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    select i.* into v_item
    from public.items i
    where i.id = p_id and i.game_id = v_game.id and i.picked_by = auth.uid() and i.used_at is null;
    if v_item.id is null
        or v_item.kind = 'talkie'
        or clock_timestamp() >= private.release_at(v_game) + make_interval(mins => v_game.duration_minutes)
    then
        return private.my_items() || jsonb_build_object('error', 'unavailable');
    end if;

    if v_item.kind in ('jammer', 'beacon') then
        v_reveal := greatest(0, floor(
            extract(epoch from clock_timestamp() - private.release_at(v_game)) / 60 / v_game.reveal_minutes
        ))::int + 1;
        if v_reveal * v_game.reveal_minutes >= v_game.duration_minutes then
            return private.my_items() || jsonb_build_object('error', 'no_reveal_left');
        elsif exists (
            select 1 from public.items i
            where i.game_id = v_game.id and i.kind = v_item.kind and i.used_reveal = v_reveal
                -- Une balise sert à tous les chasseurs, un brouilleur à son porteur seulement.
                and (i.kind = 'beacon' or i.picked_by = auth.uid())
        ) then
            return private.my_items() || jsonb_build_object('error', 'already_active');
        end if;
        update public.items set used_at = clock_timestamp(), used_reveal = v_reveal where id = p_id;
        return private.my_items();
    end if;

    if p_probe is null or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng)) then
        return private.my_items() || jsonb_build_object('error', 'unavailable');
    end if;
    update public.items set used_at = clock_timestamp() where id = p_id;
    insert into public.probes (id, game_id, user_id, role, kind, lat, lng)
    values (p_probe, v_game.id, auth.uid(), v_role, v_item.kind, p_lat, p_lng);
    perform private.tell_team(
        v_game.id, case v_role when 'hunter' then 'fugitive' else 'hunter' end,
        'probe', jsonb_build_object('id', p_probe)
    );
    return private.my_items();
end
$$;

-- Réponse automatique d'un téléphone visé par un radar ou une boussole. Le camp d'en face n'en reçoit
-- qu'un cercle (radar, à moins de 300 m) ou une direction arrondie (boussole).
create function public.answer_probe(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_range constant double precision := 300;
    c_radius constant int := 60;
    c_meters_per_degree constant double precision := 111320;
    c_lifetime constant interval := interval '20 seconds';
    v_probe public.probes;
    v_meters double precision;
    v_distance double precision := c_radius * 0.85 * sqrt(random());
    v_angle double precision := 2 * pi() * random();
begin
    select b.* into v_probe
    from public.probes b join public.game_players p on p.game_id = b.game_id and p.role <> b.role
    where b.id = p_id and p.user_id = auth.uid()
    for update of b;
    if v_probe.id is null
        or auth.uid() = any (v_probe.answered)
        or clock_timestamp() > v_probe.created_at + c_lifetime
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
    then
        return '{}'::jsonb;
    end if;

    v_meters := private.meters_between(v_probe.lat, v_probe.lng, p_lat, p_lng);
    update public.probes
    set answered = answered || auth.uid(), nearest = least(nearest, v_meters)
    where id = p_id;

    if v_probe.kind = 'radar' and v_meters <= c_range then
        perform private.tell_team(v_probe.game_id, v_probe.role, 'contact', jsonb_build_object(
            'probe', p_id,
            'center', jsonb_build_object(
                'lat', p_lat + v_distance * cos(v_angle) / c_meters_per_degree,
                'lng', p_lng + v_distance * sin(v_angle) / (c_meters_per_degree * cos(radians(p_lat)))
            ),
            'radius', c_radius
        ));
    elsif v_probe.kind = 'compass' and (v_probe.nearest is null or v_meters < v_probe.nearest) then
        perform private.tell_team(v_probe.game_id, v_probe.role, 'heading', jsonb_build_object(
            'probe', p_id,
            'bearing', (round(degrees(atan2(
                (p_lng - v_probe.lng) * cos(radians(v_probe.lat)), p_lat - v_probe.lat
            )) / 10)::int * 10 + 360) % 360
        ));
    end if;
    return '{}'::jsonb;
end
$$;

-- Comme avant, mais une balise resserre les cercles et un brouilleur éloigne celui de son porteur.
create or replace function public.send_signature(p_index int, p_lat double precision, p_lng double precision) returns jsonb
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
        v_radius := 75;
    end if;
    if exists (
        select 1 from public.items i
        where i.picked_by = auth.uid() and i.kind = 'jammer' and i.used_reveal = p_index
    ) then
        -- Assez loin pour que le cercle ne contienne plus le fugitif.
        v_distance := 300 + 150 * random();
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

-- Comme avant, mais le vocal d'un camp attend son talkie.
create or replace function public.voice_access() returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    v_game public.games;
    v_role text;
begin
    select g.* into v_game
    from public.games g join public.game_players p on p.game_id = g.id
    where p.user_id = auth.uid();
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.started_at is null then
        return jsonb_build_object('room', 'lobby:' || v_game.id, 'identity', auth.uid());
    end if;

    select p.role into v_role from public.game_players p where p.user_id = auth.uid();
    if not private.has_voice(v_game.id, v_role) then
        return jsonb_build_object('error', 'no_talkie');
    end if;
    return jsonb_build_object(
        -- L'heure de départ rend le salon propre à cette manche : après un échange de rôles, rester
        -- connecté à l'ancien ne permet pas d'écouter l'autre camp.
        'room', 'team:' || v_game.id || ':' || private.epoch_ms(v_game.started_at) || ':' || v_role,
        'identity', auth.uid()
    );
end
$$;

-- Droits et nettoyage ----------------------------------------------------------------------------

revoke execute on function
    private.meters_between(double precision, double precision, double precision, double precision),
    private.is_in_zone(jsonb, jsonb), private.has_voice(uuid, text), private.release_at(public.games),
    private.my_items(), private.tell_team(uuid, text, text, jsonb), private.place_items(public.games, jsonb)
from public, anon, authenticated;
revoke execute on function
    public.update_game_settings(text, int, int, int, int), public.start_game(jsonb), public.get_items(),
    public.pick_item(uuid, double precision, double precision),
    public.use_item(uuid, uuid, double precision, double precision),
    public.answer_probe(uuid, double precision, double precision)
from public, anon;
grant execute on function
    public.update_game_settings(text, int, int, int, int), public.start_game(jsonb), public.get_items(),
    public.pick_item(uuid, double precision, double precision),
    public.use_item(uuid, uuid, double precision, double precision),
    public.answer_probe(uuid, double precision, double precision)
to authenticated;

-- Une recherche contient la position de son auteur : elle ne reste que le temps des réponses.
select cron.schedule('planque-probes', '* * * * *', $$
    delete from public.probes where created_at < now() - interval '30 seconds';
$$);
