-- Pause d'urgence, avatars, et salons vocaux qui changent avec la composition des camps.

alter table public.games
    add column paused_at timestamptz,
    add column paused_by uuid,
    add column paused_total interval not null default '0';
alter table public.game_players
    add column avatar text,
    add column plus boolean not null default false;

-- Une nouvelle manche repart sans pause.
create function private.forget_pause() returns trigger
language plpgsql set search_path = '' as $$
begin
    new.paused_at := null;
    new.paused_by := null;
    new.paused_total := '0';
    return new;
end
$$;
create trigger forget_pause before update of started_at on public.games
for each row when (new.started_at is null or old.started_at is null) execute function private.forget_pause();

-- Comme avant, ou partie en pause : plus rien ne se joue.
create or replace function private.is_out() returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.game_players p join public.games g on g.id = p.game_id
        where p.user_id = auth.uid()
            and (g.ended_at is not null or g.paused_at is not null
                or (p.role = 'fugitive' and p.captured_at is not null))
    )
$$;

alter function private.lobby(uuid) rename to lobby_without_profiles;

create function private.lobby(p_game_id uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
    select private.lobby_without_profiles(g.id) || jsonb_build_object(
        'paused_at', private.epoch_ms(g.paused_at),
        'paused_by', g.paused_by,
        -- Ne bouge pas avec les pauses, contrairement à started_at.
        'launched_at', private.epoch_ms(g.started_at - g.paused_total),
        'players', (
            select coalesce(jsonb_agg(
                entry.value || jsonb_build_object('avatar', p.avatar, 'plus', p.plus) order by entry.ordinality
            ), '[]'::jsonb)
            from jsonb_array_elements(private.lobby_without_profiles(g.id) -> 'players') with ordinality as entry
            join public.game_players p on p.user_id = (entry.value ->> 'id')::uuid
        )
    )
    from public.games g
    where g.id = p_game_id
$$;

-- N'importe quel joueur, même capturé : c'est une sécurité.
create function public.pause_game() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.started_at is not null and v_game.ended_at is null and v_game.paused_at is null
        and clock_timestamp() < private.end_at(v_game)
    then
        update public.games set paused_at = clock_timestamp(), paused_by = auth.uid() where id = v_game.id;
        return private.publish(v_game.id);
    end if;
    return private.lobby(v_game.id);
end
$$;

-- Tout ce qui se déduit d'une heure est décalé de la durée de la pause.
create function public.resume_game() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_pause interval;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.paused_at is null then
        return private.lobby(v_game.id);
    elsif auth.uid() not in (v_game.host_id, v_game.paused_by) then
        return jsonb_build_object('error', 'not_host');
    end if;
    v_pause := clock_timestamp() - v_game.paused_at;
    update public.games
    set started_at = started_at + v_pause, paused_total = paused_total + v_pause, paused_at = null, paused_by = null
    where id = v_game.id;
    update public.contacts set expires_at = expires_at + v_pause where game_id = v_game.id;
    update public.extraction_zones
    set held_at = held_at + v_pause, contested_at = contested_at + v_pause
    where game_id = v_game.id;
    update public.powers
    set used_at = used_at + v_pause,
        until_at = until_at + v_pause,
        state = case when state ? 'running_at' then state || jsonb_build_object(
            'running_at', (state ->> 'running_at')::double precision + extract(epoch from v_pause)
        ) else state end
    where game_id = v_game.id;
    return private.publish(v_game.id);
end
$$;

-- Avatar et badge, purement décoratifs. Modifiables à tout moment.
create function public.set_profile(p_avatar text, p_plus boolean) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif p_plus is null or (p_avatar is not null and p_avatar not in (
        'fox', 'wolf', 'owl', 'rabbit', 'bear', 'raccoon', 'tiger', 'frog', 'eagle', 'snake', 'shark', 'cat',
        'dragon', 'unicorn', 'ghost', 'robot'
    )) then
        return jsonb_build_object('error', 'invalid_settings');
    end if;
    update public.game_players set avatar = p_avatar, plus = p_plus where user_id = auth.uid();
    return private.publish(v_game.id);
end
$$;

-- Un capturé n'a plus de salon, et les autres en changent : y rester connecté ne sert plus à rien.
alter function public.voice_access() set schema private;

create function public.voice_access() returns jsonb
language sql stable security definer set search_path = '' as $$
    select case
        when private.is_out() then jsonb_build_object('error', 'not_in_game')
        when v.access ->> 'room' like 'team:%' then v.access || jsonb_build_object(
            'room', regexp_replace(v.access ->> 'room', ':(hunter|fugitive)$', ':' || (
                select g.team_round from public.game_players p join public.games g on g.id = p.game_id
                where p.user_id = auth.uid()
            ) || ':\1')
        )
        else v.access
    end
    from (select private.voice_access() as access) as v
$$;

revoke execute on function
    private.forget_pause(), private.lobby(uuid), private.lobby_without_profiles(uuid), private.voice_access()
from public, anon, authenticated;
revoke execute on function
    public.pause_game(), public.resume_game(), public.set_profile(text, boolean), public.voice_access()
from public, anon;
grant execute on function
    public.pause_game(), public.resume_game(), public.set_profile(text, boolean), public.voice_access()
to authenticated;
