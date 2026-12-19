-- En cas de triche, l'hôte déclare un fugitif capturé, sans contact ni code.

-- Reste possible même si l'hôte est capturé : il arbitre. Personne n'y gagne de capture. Une immunité ne
-- protège pas : elle n'empêche que les contacts. En Rôle caché, un refus apprend à l'hôte que ce joueur est
-- un chasseur ; l'app le prévient avant.
create function public.force_capture(p_player_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    elsif v_game.started_at is null or v_game.ended_at is not null or v_game.paused_at is not null
        or clock_timestamp() >= private.end_at(v_game)
    then
        return private.lobby(v_game.id);
    end if;

    -- Les mêmes effets que public.capture.
    update public.game_players
    set captured_at = clock_timestamp(),
        start_role = coalesce(start_role, role),
        role = case v_game.mode when 'infected' then 'hunter' else role end
    where user_id = p_player_id and game_id = v_game.id and role = 'fugitive' and captured_at is null;
    if not found then
        return jsonb_build_object('error', 'not_fugitive');
    end if;
    delete from public.contacts where fugitive_id = p_player_id;
    delete from public.signatures where user_id = p_player_id;
    update public.items set used_at = clock_timestamp() where picked_by = p_player_id and used_at is null;
    perform private.check_end(v_game.id);
    return private.publish(v_game.id);
end
$$;

revoke execute on function public.force_capture(uuid) from public, anon;
grant execute on function public.force_capture(uuid) to authenticated;
