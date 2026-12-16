-- Captures, extraction et fin de partie.
--
-- Contact : le chasseur demande, les téléphones des fugitifs répondent avec leur position, et le serveur
-- dit seulement si l'un d'eux est assez près. Le chasseur a alors 60 s pour obtenir le code affiché sur
-- le téléphone du fugitif, à la main ou par QR code.
-- Classique : un fugitif capturé sort du jeu. Infecté : il passe chasseur.
-- Extraction (Classique) : trois zones, une seule vraie, ouvertes à la moitié de la chasse.

alter table public.games
    add column ended_at timestamptz,
    add column winner text check (winner in ('hunter', 'fugitive'));

alter table public.game_players
    -- Le rôle à rendre au retour au salon, quand le jeu l'a changé.
    add column start_role text,
    add column captured_at timestamptz,
    add column catches int not null default 0;

create table public.contacts (
    hunter_id uuid not null references public.game_players (user_id) on delete cascade,
    fugitive_id uuid not null references public.game_players (user_id) on delete cascade,
    game_id uuid not null references public.games (id) on delete cascade,
    code text not null,
    attempts int not null default 0,
    expires_at timestamptz not null,
    primary key (hunter_id, fugitive_id)
);
create index contacts_fugitive_id_idx on public.contacts (fugitive_id);
create index contacts_game_id_idx on public.contacts (game_id);

create table public.extraction_zones (
    id uuid primary key default gen_random_uuid(),
    game_id uuid not null references public.games (id) on delete cascade,
    lat double precision not null,
    lng double precision not null,
    is_real boolean not null,
    -- Les fugitifs savent que celle-ci est fausse.
    ruled_out boolean not null default false,
    held interval not null default '0',
    held_at timestamptz,
    contested_at timestamptz
);
create index extraction_zones_game_id_idx on public.extraction_zones (game_id);

alter table public.contacts enable row level security;
alter table public.extraction_zones enable row level security;
revoke all on public.contacts, public.extraction_zones from anon, authenticated;

-- Comme avant, plus l'issue de la partie et le parcours de chacun.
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
        -- Les téléphones s'y calent : leur propre horloge peut être fausse.
        'server_time', private.epoch_ms(clock_timestamp()),
        'signatures', (
            select coalesce(jsonb_agg(private.signature_json(s) order by s.user_id), '[]'::jsonb)
            from public.signatures s
            where s.game_id = g.id
        ),
        'players', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', p.user_id, 'nickname', p.nickname, 'role', p.role, 'ready', p.ready,
                'captured_at', private.epoch_ms(p.captured_at), 'catches', p.catches
            ) order by p.joined_at, p.user_id), '[]'::jsonb)
            from public.game_players p
            where p.game_id = g.id
        )
    )
    from public.games g
    where g.id = p_game_id
$$;

-- Comme avant, sauf qu'une capture peut changer le rôle : c'est la contamination du mode Infecté.
create or replace function private.freeze_running_game() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_table_name = 'games' then
        if old.started_at is not null and new.started_at is not null
            and (new.mode, new.duration_minutes, new.head_start_minutes, new.reveal_minutes, new.zone)
                is distinct from
                (old.mode, old.duration_minutes, old.head_start_minutes, old.reveal_minutes, old.zone)
        then
            raise exception 'La partie est lancée';
        end if;
    elsif new.role <> old.role
        and new.captured_at is not distinct from old.captured_at
        and exists (select 1 from public.games g where g.id = old.game_id and g.started_at is not null)
    then
        raise exception 'La partie est lancée';
    end if;
    return new;
end
$$;

-- Fonctions internes ---------------------------------------------------------------------------

create function private.end_at(p_game public.games) returns timestamptz
language sql immutable set search_path = '' as $$
    select private.release_at(p_game) + make_interval(mins => p_game.duration_minutes)
$$;

create function private.zones_open_at(p_game public.games) returns timestamptz
language sql immutable set search_path = '' as $$
    select private.release_at(p_game) + make_interval(secs => p_game.duration_minutes * 30)
$$;

-- Capturé, ou partie finie avant l'heure : le joueur ne peut plus agir.
create function private.is_out() returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.game_players p join public.games g on g.id = p.game_id
        where p.user_id = auth.uid()
            and (g.ended_at is not null or (p.role = 'fugitive' and p.captured_at is not null))
    )
$$;

-- Décide de la victoire quand un camp n'a plus personne. La fin au chrono se déduit de l'heure.
create function private.check_end(p_game_id uuid) returns void
language sql security definer set search_path = '' as $$
    update public.games g
    set ended_at = clock_timestamp(),
        winner = case when exists (
            select 1 from public.game_players p
            where p.game_id = g.id and p.role = 'fugitive' and p.captured_at is null
        ) then 'fugitive' else 'hunter' end
    where g.id = p_game_id and g.started_at is not null and g.ended_at is null
        and clock_timestamp() < private.end_at(g)
        and (
            not exists (
                select 1 from public.game_players p
                where p.game_id = g.id and p.role = 'fugitive' and p.captured_at is null
            )
            or not exists (select 1 from public.game_players p where p.game_id = g.id and p.role = 'hunter')
        )
$$;

-- Comme avant, mais un départ peut finir la partie.
create or replace function private.remove_player(p_user_id uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games;
    v_next_host uuid;
begin
    select g.* into v_game
    from public.games g
    where g.id = (select p.game_id from public.game_players p where p.user_id = p_user_id)
    for update;
    if v_game.id is null then
        return;
    end if;

    delete from public.game_players where user_id = p_user_id and game_id = v_game.id;
    select p.user_id into v_next_host
    from public.game_players p
    where p.game_id = v_game.id
    order by p.joined_at, p.user_id
    limit 1;

    if v_next_host is null then
        delete from public.games where id = v_game.id;
        return;
    end if;
    if v_game.host_id = p_user_id then
        update public.games set host_id = v_next_host where id = v_game.id;
    end if;
    perform private.check_end(v_game.id);
    perform private.publish(v_game.id);
end
$$;

-- Un joueur capturé n'entend plus son camp : il est à côté d'un chasseur.
create or replace function private.can_use_team(p_topic text) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.game_players p join public.games g on g.id = p.game_id
        where p.user_id = auth.uid()
            and g.started_at is not null
            and (p.role = 'hunter' or p.captured_at is null)
            and p_topic = 'team:' || p.game_id || ':' || p.role
    )
$$;

alter function private.my_items() rename to my_objects;

-- Objets et missions, plus les zones d'extraction et les contacts en cours.
create function private.my_items() returns jsonb
language sql stable security definer set search_path = '' as $$
    select case
        when private.is_out() then
            jsonb_build_object('voice', false, 'items', '[]'::jsonb, 'missions', '[]'::jsonb)
        else private.my_objects() || jsonb_build_object(
            'zones_open_at', private.epoch_ms(private.zones_open_at(g)),
            'zones', (
                select coalesce(jsonb_agg(jsonb_build_object(
                    'id', z.id, 'center', jsonb_build_object('lat', z.lat, 'lng', z.lng),
                    -- Un chasseur ne sait pas ce que les fugitifs ont appris.
                    'ruled_out', z.ruled_out and p.role = 'fugitive'
                ) order by z.id), '[]'::jsonb)
                from public.extraction_zones z
                where z.game_id = g.id
            ),
            'contacts', (
                select coalesce(jsonb_agg(jsonb_build_object(
                    'player_id', case p.role when 'hunter' then c.fugitive_id else c.hunter_id end,
                    'expires_at', private.epoch_ms(c.expires_at),
                    'code', case p.role when 'fugitive' then c.code end
                ) order by c.expires_at), '[]'::jsonb)
                from public.contacts c
                where (c.hunter_id = p.user_id or c.fugitive_id = p.user_id) and c.expires_at > clock_timestamp()
            )
        )
    end
    from public.game_players p join public.games g on g.id = p.game_id
    where p.user_id = auth.uid()
$$;

create function private.refuse() returns jsonb
language sql stable security definer set search_path = '' as $$
    select private.my_items() || jsonb_build_object('error', 'unavailable')
$$;

-- Trois zones éloignées les unes des autres : la première au hasard, puis chaque fois la plus loin des
-- précédentes. Rend les endroits restants.
create function private.place_zones(p_game_id uuid, p_places jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_place jsonb;
    v_real int := 1 + floor(random() * 3);
begin
    for v_index in 1..3 loop
        select place into v_place
        from jsonb_array_elements(p_places) as place
        order by (
            select min(private.meters_between(
                z.lat, z.lng, (place ->> 'lat')::double precision, (place ->> 'lng')::double precision
            ))
            from public.extraction_zones z
            where z.game_id = p_game_id
        ) desc nulls last, random()
        limit 1;
        insert into public.extraction_zones (game_id, lat, lng, is_real)
        values (
            p_game_id, (v_place ->> 'lat')::double precision, (v_place ->> 'lng')::double precision,
            v_index = v_real
        );
        p_places := (
            select coalesce(jsonb_agg(place), '[]'::jsonb)
            from jsonb_array_elements(p_places) as place
            where place <> v_place
        );
    end loop;
    return p_places;
end
$$;

-- Fonctions appelées par l'app -----------------------------------------------------------------

-- Les anciennes versions restent, appelées seulement par les nouvelles.
alter function public.start_game(jsonb) set schema private;
alter function public.pick_item(uuid, double precision, double precision) set schema private;
alter function public.use_item(uuid, uuid, double precision, double precision) set schema private;
alter function public.finish_mission(uuid, double precision, double precision) set schema private;
alter function public.answer_probe(uuid, double precision, double precision) set schema private;
alter function public.send_signature(int, double precision, double precision) set schema private;

create function public.start_game(p_places jsonb default '[]'::jsonb) returns jsonb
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
    if v_ready and v_game.mode = 'infected'
        and (select count(*) from public.game_players p where p.game_id = v_game.id) >= 2
    then
        -- Le Patient Zéro est tiré au sort : les rôles du salon ne comptent pas.
        update public.game_players p
        set role = case when p.user_id = (
            select q.user_id from public.game_players q where q.game_id = v_game.id order by random() limit 1
        ) then 'hunter' else 'fugitive' end
        where p.game_id = v_game.id;
    elsif v_ready and v_game.mode = 'classic'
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
    update public.games set started_at = null, ended_at = null, winner = null where id = v_game.id;
    update public.game_players
    set ready = false, role = coalesce(start_role, role), start_role = null, captured_at = null, catches = 0
    where game_id = v_game.id;
    delete from public.signatures where game_id = v_game.id;
    delete from public.items where game_id = v_game.id;
    delete from public.probes where game_id = v_game.id;
    delete from public.missions where game_id = v_game.id;
    delete from public.contacts where game_id = v_game.id;
    delete from public.extraction_zones where game_id = v_game.id;
    return private.publish(v_game.id);
end
$$;

create function public.pick_item(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language sql security definer set search_path = '' as $$
    select case when private.is_out() then private.refuse() else private.pick_item(p_id, p_lat, p_lng) end
$$;

create function public.use_item(
    p_id uuid, p_probe uuid, p_lat double precision, p_lng double precision
) returns jsonb
language sql security definer set search_path = '' as $$
    select case when private.is_out() then private.refuse() else private.use_item(p_id, p_probe, p_lat, p_lng) end
$$;

create function public.send_signature(p_index int, p_lat double precision, p_lng double precision) returns jsonb
language sql security definer set search_path = '' as $$
    select case
        when private.is_out() then jsonb_build_object('error', 'invalid_signature')
        else private.send_signature(p_index, p_lat, p_lng)
    end
$$;

-- Comme avant, mais une mission discrète ou publique écarte aussi une fausse zone (« clue »).
create function public.finish_mission(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_answer jsonb;
    v_game_id uuid;
begin
    if private.is_out() then
        return private.refuse();
    end if;
    v_answer := private.finish_mission(p_id, p_lat, p_lng);
    if v_answer ->> 'reward' not in ('wide', 'team_wide') or not v_answer ? 'reward' then
        return v_answer;
    end if;

    select p.game_id into v_game_id from public.game_players p where p.user_id = auth.uid();
    update public.extraction_zones set ruled_out = true
    where id = (
        select z.id from public.extraction_zones z
        where z.game_id = v_game_id and not z.is_real and not z.ruled_out
        order by random() limit 1
    );
    if not found then
        return v_answer;
    end if;
    return v_answer || private.my_items() || jsonb_build_object('clue', true);
end
$$;

-- Cherche un fugitif à portée de main. La réponse arrive par le message « touch ».
create function public.start_contact(p_probe uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    -- Sans quoi le bouton servirait de radar.
    c_pause constant interval := interval '10 seconds';
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif private.is_out()
        or not exists (select 1 from public.game_players p where p.user_id = auth.uid() and p.role = 'hunter')
        or v_game.started_at is null
        or clock_timestamp() < private.release_at(v_game)
        or clock_timestamp() >= private.end_at(v_game)
        or p_probe is null
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or exists (
            select 1 from public.probes b
            where b.user_id = auth.uid() and b.kind = 'touch' and b.created_at > clock_timestamp() - c_pause
        )
    then
        return private.refuse();
    end if;
    insert into public.probes (id, game_id, user_id, role, kind, lat, lng)
    values (p_probe, v_game.id, auth.uid(), 'hunter', 'touch', p_lat, p_lng);
    perform private.tell_team(v_game.id, 'fugitive', 'probe', jsonb_build_object('id', p_probe));
    return private.my_items();
end
$$;

create function public.answer_probe(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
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
    if v_probe.id is null then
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

create function public.capture(p_code text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_max_attempts constant int := 5;
    v_game public.games := private.lock_my_game();
    v_fugitive uuid;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif private.is_out() or clock_timestamp() >= private.end_at(v_game) or not exists (
        select 1 from public.contacts c
        where c.hunter_id = auth.uid() and c.expires_at > clock_timestamp() and c.attempts < c_max_attempts
    ) then
        return private.my_items() || jsonb_build_object('error', 'no_contact');
    end if;

    select c.fugitive_id into v_fugitive
    from public.contacts c
    where c.hunter_id = auth.uid() and c.expires_at > clock_timestamp() and c.attempts < c_max_attempts
        and c.code = p_code
    limit 1;
    if v_fugitive is null then
        update public.contacts set attempts = attempts + 1 where hunter_id = auth.uid();
        return private.my_items() || jsonb_build_object('error', 'wrong_code');
    end if;

    update public.game_players
    set captured_at = clock_timestamp(),
        start_role = coalesce(start_role, role),
        role = case v_game.mode when 'infected' then 'hunter' else role end
    where user_id = v_fugitive;
    update public.game_players set catches = catches + 1 where user_id = auth.uid();
    delete from public.contacts where fugitive_id = v_fugitive;
    delete from public.signatures where user_id = v_fugitive;
    -- Ses objets ne changent pas de camp avec lui.
    update public.items set used_at = clock_timestamp() where picked_by = v_fugitive and used_at is null;
    perform private.check_end(v_game.id);
    perform private.publish(v_game.id);
    return private.my_items() || jsonb_build_object('captured', v_fugitive);
end
$$;

-- Chaque téléphone dans une zone ouverte l'appelle toutes les 10 s. Une fausse zone se comporte comme la
-- vraie jusqu'à ce que les fugitifs l'aient tenue 30 s.
create function public.hold_zone(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_radius constant double precision := 45;
    c_needed constant interval := interval '120 seconds';
    c_bluff constant interval := interval '30 seconds';
    -- Au-delà, la présence est interrompue.
    c_memory constant interval := interval '25 seconds';
    v_game public.games := private.lock_my_game();
    v_now timestamptz := clock_timestamp();
    v_zone public.extraction_zones;
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_contested boolean;
    v_progress jsonb;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    select z.* into v_zone from public.extraction_zones z where z.id = p_id and z.game_id = v_game.id;
    if v_zone.id is null or v_zone.ruled_out and v_role = 'fugitive'
        or private.is_out()
        or v_now < private.zones_open_at(v_game) or v_now >= private.end_at(v_game)
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or private.meters_between(v_zone.lat, v_zone.lng, p_lat, p_lng) > c_radius
    then
        return private.refuse();
    end if;

    if v_role = 'hunter' then
        update public.extraction_zones set contested_at = v_now where id = p_id;
        return private.my_items();
    end if;

    v_contested := coalesce(v_zone.contested_at > v_now - c_memory, false);
    update public.extraction_zones
    set held_at = v_now,
        held = held + case
            when v_contested or held_at is null or held_at < v_now - c_memory then interval '0'
            else v_now - held_at
        end
    where id = p_id
    returning * into v_zone;

    if v_zone.is_real and v_zone.held >= c_needed then
        update public.games set ended_at = v_now, winner = 'fugitive' where id = v_game.id;
        perform private.publish(v_game.id);
        return private.my_items();
    end if;
    v_progress := jsonb_build_object(
        'percent', floor(100 * extract(epoch from v_zone.held) / extract(epoch from c_needed))::int,
        'contested', v_contested
    );
    -- Les chasseurs savent qu'une extraction est en cours, pas où.
    perform private.tell_team(v_game.id, 'hunter', 'extraction', v_progress);
    perform private.tell_team(v_game.id, 'fugitive', 'extraction', v_progress || jsonb_build_object('zone_id', p_id));
    if not v_zone.is_real and v_zone.held >= c_bluff then
        update public.extraction_zones set ruled_out = true where id = p_id;
        perform private.tell_team(v_game.id, 'fugitive', 'items', '{}'::jsonb);
    end if;
    return private.my_items();
end
$$;

-- Droits ---------------------------------------------------------------------------------------

revoke execute on function
    private.end_at(public.games), private.zones_open_at(public.games), private.is_out(),
    private.check_end(uuid), private.my_objects(), private.my_items(), private.refuse(),
    private.place_zones(uuid, jsonb), private.start_game(jsonb),
    private.pick_item(uuid, double precision, double precision),
    private.use_item(uuid, uuid, double precision, double precision),
    private.finish_mission(uuid, double precision, double precision),
    private.answer_probe(uuid, double precision, double precision),
    private.send_signature(int, double precision, double precision)
from public, anon, authenticated;
revoke execute on function
    public.start_game(jsonb), public.pick_item(uuid, double precision, double precision),
    public.use_item(uuid, uuid, double precision, double precision),
    public.finish_mission(uuid, double precision, double precision),
    public.answer_probe(uuid, double precision, double precision),
    public.send_signature(int, double precision, double precision),
    public.start_contact(uuid, double precision, double precision), public.capture(text),
    public.hold_zone(uuid, double precision, double precision)
from public, anon;
grant execute on function
    public.start_game(jsonb), public.pick_item(uuid, double precision, double precision),
    public.use_item(uuid, uuid, double precision, double precision),
    public.finish_mission(uuid, double precision, double precision),
    public.answer_probe(uuid, double precision, double precision),
    public.send_signature(int, double precision, double precision),
    public.start_contact(uuid, double precision, double precision), public.capture(text),
    public.hold_zone(uuid, double precision, double precision)
to authenticated;
