-- L'hôte peut lâcher les chasseurs plus tôt, et tout le monde se parle jusqu'à leur départ.

create function public.skip_head_start() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_skipped interval;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    end if;
    v_skipped := private.release_at(v_game) - clock_timestamp();
    if v_game.started_at is null or v_game.ended_at is not null or v_game.paused_at is not null
        or v_skipped <= interval '0'
    then
        return private.lobby(v_game.id);
    end if;
    -- L'inverse d'une pause : paused_total compense, pour que launched_at ne bouge pas.
    update public.games
    set started_at = started_at - v_skipped, paused_total = paused_total - v_skipped
    where id = v_game.id;
    -- shift_pact ne suit que les pauses.
    update public.pacts set due_at = due_at - v_skipped where game_id = v_game.id;
    return private.publish(v_game.id);
end
$$;

-- Comme avant, mais avant le départ des chasseurs tous les joueurs partagent le salon d'avant-partie.
create or replace function public.voice_access() returns jsonb
language sql stable security definer set search_path = '' as $$
    select case
        when private.is_out() then jsonb_build_object('error', 'not_in_game')
        when s.waiting_in is not null then jsonb_build_object('room', 'lobby:' || s.waiting_in, 'identity', auth.uid())
        when private.has_effect(auth.uid(), 'mute') then jsonb_build_object('error', 'no_talkie')
        when s.access ->> 'room' like 'team:%' then s.access || jsonb_build_object(
            'room', regexp_replace(s.access ->> 'room', ':(hunter|fugitive)$', ':' || (
                select g.team_round from public.game_players p join public.games g on g.id = p.game_id
                where p.user_id = auth.uid()
            ) || ':\1')
        )
        else s.access
    end
    from (
        select private.voice_access() as access, (
            select g.id from public.game_players p join public.games g on g.id = p.game_id
            where p.user_id = auth.uid() and g.started_at is not null
                and clock_timestamp() < private.release_at(g)
        ) as waiting_in
    ) as s
$$;

revoke execute on function public.skip_head_start() from public, anon;
grant execute on function public.skip_head_start() to authenticated;
