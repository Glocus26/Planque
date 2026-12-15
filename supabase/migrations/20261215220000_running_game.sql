-- Partie en cours : lancement, révélations des fugitifs et positions d'équipe.
--
-- Le serveur ne fixe que l'heure de départ. Chaque téléphone en déduit la suite :
--   départ des chasseurs = started_at + avance
--   révélation n°k       = départ des chasseurs + k × intervalle
--   fin                  = départ des chasseurs + durée

-- null tant que les joueurs sont dans le salon.
alter table public.games add column started_at timestamptz;

-- Dernière révélation de chaque fugitif : un cercle qui le contient, jamais sa position exacte.
create table public.signatures (
    user_id uuid primary key references public.game_players (user_id) on delete cascade,
    game_id uuid not null references public.games (id) on delete cascade,
    reveal_index int not null,
    lat double precision not null,
    lng double precision not null,
    radius int not null
);
create index signatures_game_id_idx on public.signatures (game_id);
alter table public.signatures enable row level security;
revoke all on public.signatures from anon, authenticated;

create function private.signature_json(s public.signatures) returns jsonb
language sql immutable set search_path = '' as $$
    select jsonb_build_object(
        'player_id', s.user_id, 'index', s.reveal_index,
        'center', jsonb_build_object('lat', s.lat, 'lng', s.lng), 'radius', s.radius
    )
$$;

create function private.epoch_ms(p_time timestamptz) returns bigint
language sql immutable set search_path = '' as $$
    select floor(extract(epoch from p_time) * 1000)::bigint
$$;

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
            'reveal_minutes', g.reveal_minutes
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

-- L'app ne propose plus ces changements une fois la partie lancée ; ceci couvre les courses.
create function private.freeze_running_game() returns trigger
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
        and exists (select 1 from public.games g where g.id = old.game_id and g.started_at is not null)
    then
        raise exception 'La partie est lancée';
    end if;
    return new;
end
$$;
create trigger freeze_running_game before update on public.games
for each row execute function private.freeze_running_game();
-- À l'arrivée dans une autre partie, join_game a déjà supprimé l'ancienne ligne.
create trigger freeze_running_game before update of role on public.game_players
for each row execute function private.freeze_running_game();

-- Comme avant, mais on n'entre pas dans une partie déjà lancée.
create or replace function public.join_game(p_code text, p_nickname text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_max_players constant int := 40;
    c_max_failures constant int := 10;
    v_user uuid := auth.uid();
    v_game_id uuid;
    v_started_at timestamptz;
begin
    if v_user is null then
        return jsonb_build_object('error', 'unauthenticated');
    end if;
    if not private.is_valid_nickname(p_nickname) then
        return jsonb_build_object('error', 'invalid_nickname');
    end if;
    if (
        select count(*) from public.failed_joins f
        where f.user_id = v_user and f.attempted_at > now() - interval '10 minutes'
    ) >= c_max_failures then
        return jsonb_build_object('error', 'too_many_attempts');
    end if;

    select g.id, g.started_at into v_game_id, v_started_at from public.games g where g.code = upper(p_code);
    if v_game_id is null then
        insert into public.failed_joins (user_id) values (v_user);
        return jsonb_build_object('error', 'not_found');
    end if;

    -- Déjà dans cette partie : on ne change que le pseudo.
    if not exists (
        select 1 from public.game_players p where p.user_id = v_user and p.game_id = v_game_id
    ) then
        if v_started_at is not null then
            return jsonb_build_object('error', 'already_started');
        end if;
        perform private.remove_player(v_user);
        -- Le verrou évite de dépasser la limite avec deux arrivées simultanées.
        perform 1 from public.games g where g.id = v_game_id for update;
        if not found then
            return jsonb_build_object('error', 'not_found');
        end if;
        if (select count(*) from public.game_players p where p.game_id = v_game_id) >= c_max_players then
            return jsonb_build_object('error', 'game_full');
        end if;
    end if;

    insert into public.game_players (user_id, game_id, nickname)
    values (v_user, v_game_id, p_nickname)
    on conflict (user_id) do update set nickname = excluded.nickname;
    return private.publish(v_game_id);
end
$$;

create function public.start_game() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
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
    update public.games set started_at = clock_timestamp() where id = v_game.id;
    return private.publish(v_game.id);
end
$$;

-- Ramène tout le monde au salon, à la fin ou en cours de partie.
create function public.stop_game() returns jsonb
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
    return private.publish(v_game.id);
end
$$;

-- Le téléphone d'un fugitif donne sa position à l'heure d'une révélation. Elle est aussitôt brouillée :
-- ni la base ni les autres téléphones ne reçoivent la vraie.
create function public.send_signature(p_index int, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_radius constant int := 150;
    c_meters_per_degree constant double precision := 111320;
    -- Les téléphones peuvent être un peu en avance sur le serveur.
    c_tolerance constant interval := interval '3 seconds';
    v_game public.games := private.lock_my_game();
    v_release timestamptz;
    v_distance double precision := c_radius * 0.85 * sqrt(random());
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

    insert into public.signatures as s (user_id, game_id, reveal_index, lat, lng, radius)
    values (
        auth.uid(), v_game.id, p_index,
        p_lat + v_distance * cos(v_angle) / c_meters_per_degree,
        p_lng + v_distance * sin(v_angle) / (c_meters_per_degree * cos(radians(p_lat))),
        c_radius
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

-- Positions d'équipe : canal « team:<id>:<rôle> », réservé à ce camp pendant la partie. Elles vont de
-- téléphone à téléphone, sans passer par les tables.
create function private.can_use_team(p_topic text) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.game_players p join public.games g on g.id = p.game_id
        where p.user_id = auth.uid()
            and g.started_at is not null
            and p_topic = 'team:' || p.game_id || ':' || p.role
    )
$$;

create policy "Une équipe reçoit ses positions"
on realtime.messages for select to authenticated
using (realtime.messages.extension = 'broadcast' and private.can_use_team((select realtime.topic())));

create policy "Une équipe partage ses positions"
on realtime.messages for insert to authenticated
with check (realtime.messages.extension = 'broadcast' and private.can_use_team((select realtime.topic())));

-- Droits.
revoke execute on function
    private.signature_json(public.signatures), private.epoch_ms(timestamptz),
    private.freeze_running_game(), private.can_use_team(text)
from public, anon, authenticated;
grant execute on function private.can_use_team(text) to authenticated;
revoke execute on function
    public.start_game(), public.stop_game(), public.send_signature(int, double precision, double precision)
from public, anon;
grant execute on function
    public.start_game(), public.stop_game(), public.send_signature(int, double precision, double precision)
to authenticated;
