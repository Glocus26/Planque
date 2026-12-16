-- Vocal : le salon auquel le joueur a droit maintenant. Avant le lancement, celui de la partie ;
-- pendant, seulement celui de son camp. La fonction Edge « voice » en fait un jeton LiveKit.

create function public.voice_access() returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    v_room text;
begin
    select case
        when g.started_at is null then 'lobby:' || g.id
        -- L'heure de départ rend le salon propre à cette manche : après un échange de rôles, rester
        -- connecté à l'ancien ne permet pas d'écouter l'autre camp.
        else 'team:' || g.id || ':' || private.epoch_ms(g.started_at) || ':' || p.role
    end
    into v_room
    from public.game_players p join public.games g on g.id = p.game_id
    where p.user_id = auth.uid();

    if v_room is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    return jsonb_build_object('room', v_room, 'identity', auth.uid());
end
$$;

revoke execute on function public.voice_access() from public, anon;
grant execute on function public.voice_access() to authenticated;
