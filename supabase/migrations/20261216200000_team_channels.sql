-- Le droit d'écouter un canal n'est vérifié qu'à l'abonnement : un joueur qui change de camp, est capturé
-- ou s'en va pourrait continuer d'entendre son ancien camp. Le nom du canal change donc à chaque fois :
-- « team:<id>:<tour>:<rôle> ».
alter table public.games add column team_round int not null default 0;

create function private.renew_team_channels() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    update public.games set team_round = team_round + 1 where id = old.game_id;
    return null;
end
$$;

create trigger renew_team_channels after update of role, captured_at on public.game_players
for each row when (old.role is distinct from new.role or old.captured_at is distinct from new.captured_at)
execute function private.renew_team_channels();
create trigger renew_team_channels_on_leave after delete on public.game_players
for each row execute function private.renew_team_channels();

create or replace function private.can_use_team(p_topic text) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.game_players p join public.games g on g.id = p.game_id
        where p.user_id = auth.uid()
            and g.started_at is not null
            and (p.role = 'hunter' or p.captured_at is null)
            and p_topic = 'team:' || g.id || ':' || g.team_round || ':' || p.role
    )
$$;

create or replace function private.tell_team(p_game_id uuid, p_role text, p_event text, p_payload jsonb) returns void
language sql security definer set search_path = '' as $$
    select realtime.send(p_payload, p_event, 'team:' || g.id || ':' || g.team_round || ':' || p_role, true)
    from public.games g
    where g.id = p_game_id
$$;

-- Comme avant, avec le tour en plus.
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

revoke execute on function private.renew_team_channels() from public, anon, authenticated;
