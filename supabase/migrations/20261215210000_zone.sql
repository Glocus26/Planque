-- Zone de jeu, choisie par l'hôte sur la carte. Deux formes :
--   {"type": "circle", "center": {"lat": 48.85, "lng": 2.35}, "radius": 500}
--   {"type": "polygon", "points": [{"lat": 48.85, "lng": 2.35}, ...]}

create function private.is_valid_point(p_point jsonb) returns boolean
language sql immutable set search_path = '' as $$
    -- « case » garantit l'ordre : on ne convertit en nombre que ce qui en est un.
    select coalesce(case
        when jsonb_typeof(p_point) = 'object'
            and p_point - array['lat', 'lng'] = '{}'::jsonb
            and jsonb_typeof(p_point -> 'lat') = 'number'
            and jsonb_typeof(p_point -> 'lng') = 'number'
        then (p_point ->> 'lat')::numeric between -85 and 85
            and (p_point ->> 'lng')::numeric between -180 and 180
    end, false)
$$;

-- Vérifie la forme et la taille. L'app vérifie en plus que le tracé ne se croise pas.
create function private.is_valid_zone(p_zone jsonb) returns boolean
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
            or jsonb_array_length(p_zone -> 'points') not between 3 and 20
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

-- null tant que l'hôte n'a pas choisi de zone.
alter table public.games add column zone jsonb check (zone is null or private.is_valid_zone(zone));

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

create function public.update_zone(p_zone jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    elsif v_game.host_id <> auth.uid() then
        return jsonb_build_object('error', 'not_host');
    elsif not private.is_valid_zone(p_zone) then
        return jsonb_build_object('error', 'invalid_zone');
    end if;
    update public.games set zone = p_zone where id = v_game.id;
    return private.publish(v_game.id);
end
$$;

revoke execute on function private.is_valid_point(jsonb), private.is_valid_zone(jsonb)
from public, anon, authenticated;
revoke execute on function public.update_zone(jsonb) from public, anon;
grant execute on function public.update_zone(jsonb) to authenticated;
