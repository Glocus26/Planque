-- Contacts automatiques, capture par l'hôte réservée au mode Classique, et zones tracées à la main.

-- Capture par l'hôte --------------------------------------------------------------------------------

alter function public.force_capture(uuid) set schema private;
create function public.force_capture(p_player_id uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.mode <> 'classic' and v_game.host_id = auth.uid() then
        return private.lobby(v_game.id);
    end if;
    return private.force_capture(p_player_id);
end
$$;

-- Zone ------------------------------------------------------------------------------------------------

-- Comme avant, mais un tracé à la main demande plus de points : 40 au lieu de 20.
create or replace function private.is_valid_zone(p_zone jsonb) returns boolean
language plpgsql immutable set search_path = '' as $$
declare
    c_max_span_meters constant numeric := 6500;
    c_meters_per_degree constant numeric := 111320;
    v_south numeric;
    v_north numeric;
    v_west numeric;
    v_east numeric;
begin
    if p_zone is null or jsonb_typeof(p_zone) <> 'object' then
        return false;
    end if;

    if p_zone ->> 'type' = 'circle' then
        return p_zone - array['type', 'center', 'radius'] = '{}'::jsonb
            and private.is_valid_point(p_zone -> 'center')
            and coalesce(jsonb_typeof(p_zone -> 'radius') = 'number', false)
            and (p_zone ->> 'radius')::numeric between 100 and 3000;
    elsif p_zone ->> 'type' = 'polygon' then
        if p_zone - array['type', 'points'] <> '{}'::jsonb
            or jsonb_typeof(p_zone -> 'points') is distinct from 'array'
            or jsonb_array_length(p_zone -> 'points') not between 3 and 40
            or exists (
                select 1 from jsonb_array_elements(p_zone -> 'points') as point
                where not private.is_valid_point(point)
            )
        then
            return false;
        end if;
        select min((point ->> 'lat')::numeric), max((point ->> 'lat')::numeric),
               min((point ->> 'lng')::numeric), max((point ->> 'lng')::numeric)
        into v_south, v_north, v_west, v_east
        from jsonb_array_elements(p_zone -> 'points') as point;
        return (v_north - v_south) * c_meters_per_degree <= c_max_span_meters
            and (v_east - v_west) * c_meters_per_degree * cos(radians(v_south)) <= c_max_span_meters;
    end if;
    return false;
end
$$;

-- Contacts automatiques -------------------------------------------------------------------------------

-- La dernière position de chaque joueur, pour comparer les deux camps. Elle n'est jamais envoyée à personne.
create table public.presences (
    user_id uuid primary key references public.game_players (user_id) on delete cascade,
    game_id uuid not null references public.games (id) on delete cascade,
    lat double precision not null,
    lng double precision not null,
    -- Pas décalée par une pause : une position d'avant la pause ne vaut plus rien.
    seen_at timestamptz not null
);
create index presences_game_id_idx on public.presences (game_id);
alter table public.presences enable row level security;
revoke all on public.presences from anon, authenticated;

select cron.schedule('planque-presences', '* * * * *', $$
    delete from public.presences where seen_at < now() - interval '2 minutes';
$$);

-- Chaque téléphone signale où il est quand il bouge, et une fois par minute sinon. Un chasseur près d'un
-- fugitif ouvre seul un contact, qui dure tant qu'ils restent proches. La réponse ne dit rien : le message
-- « touch » prévient les deux camps. En Rôle caché, il trahirait les rôles : la radio reste manuelle.
create function public.signal_presence(p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    -- 40 m, plus un peu d'erreur GPS.
    c_range constant double precision := 45;
    -- Un téléphone immobile se signale une fois par minute.
    c_memory constant interval := interval '90 seconds';
    c_window constant interval := interval '60 seconds';
    c_renew constant interval := interval '20 seconds';
    c_max_attempts constant int := 5;
    v_game public.games := private.lock_my_game();
    v_now timestamptz := clock_timestamp();
    v_role text := (select p.role from public.game_players p where p.user_id = auth.uid());
    v_pair record;
    v_code text;
    v_touched boolean := false;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif private.is_out() or v_game.mode = 'hidden'
        or v_game.started_at is null or v_now < private.release_at(v_game) or v_now >= private.end_at(v_game)
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
    then
        return '{}'::jsonb;
    end if;

    insert into public.presences (user_id, game_id, lat, lng, seen_at)
    values (auth.uid(), v_game.id, p_lat, p_lng, v_now)
    on conflict (user_id) do update
    set game_id = excluded.game_id, lat = excluded.lat, lng = excluded.lng, seen_at = excluded.seen_at;

    for v_pair in
        select n.hunter_id, n.fugitive_id
        from (
            select case v_role when 'hunter' then auth.uid() else o.user_id end as hunter_id,
                   case v_role when 'hunter' then o.user_id else auth.uid() end as fugitive_id
            from public.game_players o
            join public.presences s on s.user_id = o.user_id and s.game_id = v_game.id
            where o.game_id = v_game.id and o.role <> v_role
                and (o.role = 'hunter' or o.captured_at is null)
                and s.seen_at > v_now - c_memory
                and private.meters_between(s.lat, s.lng, p_lat, p_lng) <= c_range
        ) as n
        -- Un contact se prolonge avant sa fin, sauf s'il n'a plus d'essais : le suivant aura un autre code.
        where not exists (
                select 1 from public.contacts c
                where c.hunter_id = n.hunter_id and c.fugitive_id = n.fugitive_id
                    and c.expires_at > v_now + case when c.attempts < c_max_attempts then c_renew else interval '0' end
            )
            -- Un chasseur soufflé doit d'abord s'éloigner.
            and not exists (
                select 1 from public.powers w
                where w.game_id = v_game.id and w.effect = 'retreat' and w.state ->> 'who' = n.hunter_id::text
                    and w.until_at > v_now
            )
    loop
        select c.code into v_code
        from public.contacts c
        where c.fugitive_id = v_pair.fugitive_id and c.expires_at > v_now
        limit 1;
        insert into public.contacts as c (hunter_id, fugitive_id, game_id, code, expires_at)
        values (
            v_pair.hunter_id, v_pair.fugitive_id, v_game.id,
            coalesce(v_code, lpad(floor(random() * 10000)::int::text, 4, '0')), v_now + c_window
        )
        on conflict (hunter_id, fugitive_id) do update
        set code = excluded.code, expires_at = excluded.expires_at,
            attempts = case when c.code = excluded.code then c.attempts else 0 end;
        -- Rien n'est inséré pour un fugitif immunisé.
        v_touched := v_touched or found;
    end loop;

    if v_touched then
        perform private.tell_team(v_game.id, role, 'touch', '{}'::jsonb)
        from unnest(array['hunter', 'fugitive']) as role;
    end if;
    return '{}'::jsonb;
end
$$;

-- Droits ----------------------------------------------------------------------------------------------

revoke execute on function private.force_capture(uuid) from public, anon, authenticated;
revoke execute on function
    public.force_capture(uuid), public.signal_presence(double precision, double precision)
from public, anon;
grant execute on function
    public.force_capture(uuid), public.signal_presence(double precision, double precision)
to authenticated;
