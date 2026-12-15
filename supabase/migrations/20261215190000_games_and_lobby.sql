-- Parties et lobby.
--
-- L'app ne lit ni n'écrit jamais les tables directement : elle appelle les fonctions de ce
-- fichier, qui vérifient l'identité de l'appelant. Chacune renvoie l'état du lobby, ou
-- {"error": "..."} : une exception annulerait aussi l'enregistrement des essais ratés.
-- Chaque changement est diffusé aux membres sur le canal privé « game:<id> ».

create schema if not exists private;
revoke all on schema private from public;
grant usage on schema private to authenticated;

-- Tables ---------------------------------------------------------------------------------------

create table public.games (
    id uuid primary key default gen_random_uuid(),
    code text not null unique check (code ~ '^[A-HJKMNP-Z2-9]{4}$'),
    host_id uuid not null references auth.users (id) on delete cascade,
    mode text not null default 'classic' check (mode in ('classic', 'infected')),
    duration_minutes int not null default 45 check (duration_minutes between 10 and 180),
    head_start_minutes int not null default 5 check (head_start_minutes between 1 and 30),
    reveal_minutes int not null default 5 check (reveal_minutes between 1 and 30),
    -- Augmente à chaque changement : l'app ignore un état plus ancien que le sien.
    version bigint not null default 1,
    created_at timestamptz not null default now()
);

create table public.game_players (
    -- Un joueur n'est que dans une partie à la fois.
    user_id uuid primary key references auth.users (id) on delete cascade,
    game_id uuid not null references public.games (id) on delete cascade,
    nickname text not null check (
        char_length(nickname) between 2 and 16
        and nickname = btrim(nickname)
        and nickname !~ '[<>[:cntrl:]]'
    ),
    role text not null default 'fugitive' check (role in ('hunter', 'fugitive')),
    ready boolean not null default false,
    joined_at timestamptz not null default clock_timestamp()
);
create index game_players_game_id_idx on public.game_players (game_id, joined_at);

create table public.failed_joins (
    user_id uuid not null references auth.users (id) on delete cascade,
    attempted_at timestamptz not null default now()
);
create index failed_joins_user_id_idx on public.failed_joins (user_id, attempted_at);

-- RLS active et aucune règle : tout accès direct est refusé.
alter table public.games enable row level security;
alter table public.game_players enable row level security;
alter table public.failed_joins enable row level security;
revoke all on public.games, public.game_players, public.failed_joins from anon, authenticated;

-- Fonctions internes ---------------------------------------------------------------------------

create function private.lobby(p_game_id uuid) returns jsonb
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

-- Numérote le changement, le diffuse aux membres et renvoie le nouvel état.
create function private.publish(p_game_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_lobby jsonb;
begin
    update public.games set version = version + 1 where id = p_game_id;
    v_lobby := private.lobby(p_game_id);
    perform realtime.send(v_lobby, 'lobby', 'game:' || p_game_id, true);
    return v_lobby;
end
$$;

-- Verrouille et renvoie la partie de l'appelant : les changements d'une partie se font un par un.
create function private.lock_my_game() returns public.games
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games;
begin
    select g.* into v_game
    from public.games g
    where g.id = (select p.game_id from public.game_players p where p.user_id = auth.uid())
    for update;
    return v_game;
end
$$;

-- Retire un joueur. Si l'hôte part, le plus ancien joueur le remplace ; une partie vide disparaît.
create function private.remove_player(p_user_id uuid) returns void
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
    perform private.publish(v_game.id);
end
$$;

create function private.is_valid_nickname(p_nickname text) returns boolean
language sql immutable set search_path = '' as $$
    select coalesce(
        char_length(p_nickname) between 2 and 16
        and p_nickname = btrim(p_nickname)
        and p_nickname !~ '[<>[:cntrl:]]', false)
$$;

-- Vrai si l'appelant est membre de la partie du canal « game:<id> ».
create function private.can_use_topic(p_topic text) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.game_players p
        where p.user_id = auth.uid() and p_topic = 'game:' || p.game_id
    )
$$;

-- Fonctions appelées par l'app -----------------------------------------------------------------

create function public.create_game(p_nickname text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_alphabet constant text := 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
    v_user uuid := auth.uid();
    v_game_id uuid;
    v_code text;
    v_random bytea;
begin
    if v_user is null then
        return jsonb_build_object('error', 'unauthenticated');
    end if;
    if not private.is_valid_nickname(p_nickname) then
        return jsonb_build_object('error', 'invalid_nickname');
    end if;
    perform private.remove_player(v_user);

    while v_game_id is null loop
        v_random := uuid_send(gen_random_uuid());
        select string_agg(substr(c_alphabet, get_byte(v_random, i) % length(c_alphabet) + 1, 1), '')
        into v_code
        from generate_series(0, 3) as i;

        insert into public.games (code, host_id) values (v_code, v_user)
        on conflict (code) do nothing
        returning id into v_game_id;
    end loop;

    insert into public.game_players (user_id, game_id, nickname, role)
    values (v_user, v_game_id, p_nickname, 'hunter');
    return private.lobby(v_game_id);
end
$$;

create function public.join_game(p_code text, p_nickname text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_max_players constant int := 40;
    c_max_failures constant int := 10;
    v_user uuid := auth.uid();
    v_game_id uuid;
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

    select g.id into v_game_id from public.games g where g.code = upper(p_code);
    if v_game_id is null then
        insert into public.failed_joins (user_id) values (v_user);
        return jsonb_build_object('error', 'not_found');
    end if;

    -- Déjà dans cette partie : on ne change que le pseudo.
    if not exists (
        select 1 from public.game_players p where p.user_id = v_user and p.game_id = v_game_id
    ) then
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

create function public.get_lobby() returns jsonb
language sql stable security definer set search_path = '' as $$
    select coalesce(
        (select private.lobby(p.game_id) from public.game_players p where p.user_id = auth.uid()),
        jsonb_build_object('error', 'not_in_game')
    )
$$;

create function public.leave_game() returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
    perform private.remove_player(auth.uid());
    return '{}'::jsonb;
end
$$;

create function public.set_ready(p_ready boolean) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    update public.game_players set ready = coalesce(p_ready, false) where user_id = auth.uid();
    return private.publish(v_game.id);
end
$$;

create function public.set_player_role(p_player_id uuid, p_role text) returns jsonb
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
    update public.game_players set role = p_role where user_id = p_player_id and game_id = v_game.id;
    return private.publish(v_game.id);
end
$$;

-- Tire les rôles au hasard : environ un chasseur pour trois fugitifs, au moins un.
create function public.shuffle_roles() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    end if;
    with drawn as (
        select p.user_id,
               row_number() over (order by random()) as position,
               greatest(1, round(count(*) over () / 4.0)) as hunters
        from public.game_players p
        where p.game_id = v_game.id
    )
    update public.game_players p
    set role = case when drawn.position <= drawn.hunters then 'hunter' else 'fugitive' end
    from drawn
    where p.user_id = drawn.user_id;
    return private.publish(v_game.id);
end
$$;

create function public.kick_player(p_player_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    end if;
    if p_player_id <> auth.uid() and exists (
        select 1 from public.game_players p where p.user_id = p_player_id and p.game_id = v_game.id
    ) then
        perform private.remove_player(p_player_id);
    end if;
    return private.lobby(v_game.id);
end
$$;

create function public.update_game_settings(
    p_mode text, p_duration_minutes int, p_head_start_minutes int, p_reveal_minutes int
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
            reveal_minutes = p_reveal_minutes
        where id = v_game.id;
    exception when check_violation or not_null_violation then
        return jsonb_build_object('error', 'invalid_settings');
    end;
    return private.publish(v_game.id);
end
$$;

-- Droits ---------------------------------------------------------------------------------------

revoke execute on all functions in schema private from public, anon, authenticated;
grant execute on function private.can_use_topic(text) to authenticated;

revoke execute on function
    public.create_game(text), public.join_game(text, text), public.get_lobby(), public.leave_game(),
    public.set_ready(boolean), public.set_player_role(uuid, text), public.shuffle_roles(),
    public.kick_player(uuid), public.update_game_settings(text, int, int, int)
from public, anon;
grant execute on function
    public.create_game(text), public.join_game(text, text), public.get_lobby(), public.leave_game(),
    public.set_ready(boolean), public.set_player_role(uuid, text), public.shuffle_roles(),
    public.kick_player(uuid), public.update_game_settings(text, int, int, int)
to authenticated;

-- Canaux : un membre reçoit les messages de sa partie et y signale sa présence. Il ne peut pas
-- diffuser lui-même : seul le serveur publie l'état du lobby.
create policy "Les membres suivent leur partie"
on realtime.messages for select to authenticated
using (
    realtime.messages.extension in ('broadcast', 'presence')
    and private.can_use_topic((select realtime.topic()))
);

create policy "Les membres signalent leur présence"
on realtime.messages for insert to authenticated
with check (
    realtime.messages.extension = 'presence'
    and private.can_use_topic((select realtime.topic()))
);

-- Nettoyage ------------------------------------------------------------------------------------

create extension if not exists pg_cron;

select cron.schedule('planque-cleanup', '17 * * * *', $$
    delete from public.games where created_at < now() - interval '24 hours';
    delete from public.failed_joins where attempted_at < now() - interval '1 hour';
$$);
