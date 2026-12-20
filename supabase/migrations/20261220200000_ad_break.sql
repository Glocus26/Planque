-- La pub vidéo de l'hôte, juste avant le lancement. Elle est dans l'app : le serveur donne seulement l'heure à
-- laquelle tous les téléphones la commencent ensemble. L'hôte lance la partie une fois la vidéo finie, pour
-- que les fugitifs ne perdent rien de leur avance.

alter table public.games add column ad_at timestamptz;

alter function private.lobby(uuid) rename to lobby_without_ad;
create function private.lobby(p_game_id uuid) returns jsonb
language sql volatile security definer set search_path = '' as $$
    select private.lobby_without_ad(g.id) || jsonb_build_object('ad_at', private.epoch_ms(g.ad_at))
    from public.games g
    where g.id = p_game_id
$$;

-- Une pub ne vaut que pour un lancement.
create function private.forget_ad() returns trigger
language plpgsql set search_path = '' as $$
begin
    new.ad_at := null;
    return new;
end
$$;
create trigger forget_ad before update of started_at on public.games
for each row execute function private.forget_ad();

-- Une seconde d'avance : le temps que tous les téléphones soient prévenus.
create function public.play_ad() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    elsif v_game.started_at is not null then
        return jsonb_build_object('error', 'already_started');
    end if;
    update public.games set ad_at = clock_timestamp() + interval '1 second' where id = v_game.id;
    return private.publish(v_game.id);
end
$$;

revoke execute on function private.lobby(uuid), private.lobby_without_ad(uuid), private.forget_ad()
    from public, anon, authenticated;
revoke execute on function public.play_ad() from public, anon;
grant execute on function public.play_ad() to authenticated;
