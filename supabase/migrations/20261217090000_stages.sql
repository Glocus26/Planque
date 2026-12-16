-- La partie se dévoile par étapes, au lieu de tout montrer dès le départ :
-- 1. avance : rien sur la carte ;
-- 2. départ des chasseurs : les objets ;
-- 3. un sixième de la chasse : les missions ;
-- 4. un tiers : les trois zones d'extraction, encore fermées (les chasseurs les voient 2 min plus tard) ;
-- 5. la moitié : elles ouvrent ;
-- 6. les trois quarts : les fausses disparaissent, il ne reste que la vraie.
-- Le serveur tait ce qui n'est pas encore apparu : une app modifiée n'en saurait pas plus.

create function private.stage_at(p_game public.games, p_stage text, p_role text) returns timestamptz
language sql immutable set search_path = '' as $$
    select private.release_at(p_game) + make_interval(secs => p_game.duration_minutes * 60 * case p_stage
        when 'missions' then 1.0 / 6 when 'zones' then 1.0 / 3 when 'open' then 1.0 / 2 when 'last' then 3.0 / 4 else 0
    end) + case when p_stage = 'zones' and p_role = 'hunter' then interval '2 minutes' else interval '0' end
$$;

alter function private.my_items() rename to my_whole_game;

create function private.my_items() returns jsonb
language sql stable security definer set search_path = '' as $$
    select v.everything || case when private.is_out() or g.started_at is null then '{}'::jsonb
    else jsonb_build_object(
        'items', case when v.now >= private.stage_at(g, 'items', p.role) then v.everything -> 'items' else '[]'::jsonb end,
        'missions', case
            when v.now >= private.stage_at(g, 'missions', p.role) then v.everything -> 'missions' else '[]'::jsonb
        end,
        'zones', (
            select coalesce(jsonb_agg(entry.value order by entry.value ->> 'id'), '[]'::jsonb)
            from jsonb_array_elements(v.everything -> 'zones') as entry
            join public.extraction_zones z on z.id = (entry.value ->> 'id')::uuid
            where v.now >= private.stage_at(g, 'zones', p.role)
                and (z.is_real or v.now < private.stage_at(g, 'last', p.role))
        )
    ) end
    from public.game_players p
    join public.games g on g.id = p.game_id
    cross join lateral (select private.my_whole_game() as everything, clock_timestamp() as now) as v
    where p.user_id = auth.uid()
$$;

-- La partie du joueur a-t-elle atteint cette étape ?
create function private.has_reached(p_stage text) returns boolean
language sql volatile security definer set search_path = '' as $$
    select coalesce((
        select clock_timestamp() >= private.stage_at(g, p_stage, p.role)
        from public.game_players p join public.games g on g.id = p.game_id
        where p.user_id = auth.uid()
    ), true)
$$;

create or replace function public.pick_item(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language sql security definer set search_path = '' as $$
    select case
        when private.is_out() or not private.has_reached('items') then private.refuse()
        else private.pick_item(p_id, p_lat, p_lng)
    end
$$;

alter function public.finish_mission(uuid, double precision, double precision) rename to finish_any_mission;
alter function public.finish_any_mission(uuid, double precision, double precision) set schema private;
alter function public.hold_zone(uuid, double precision, double precision) set schema private;

create function public.finish_mission(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language sql security definer set search_path = '' as $$
    select case
        when private.has_reached('missions') then private.finish_any_mission(p_id, p_lat, p_lng)
        else private.refuse()
    end
$$;

create function public.hold_zone(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language sql security definer set search_path = '' as $$
    select case
        when private.has_reached('last')
            and exists (select 1 from public.extraction_zones z where z.id = p_id and not z.is_real)
        then private.refuse()
        else private.hold_zone(p_id, p_lat, p_lng)
    end
$$;

revoke execute on function
    private.stage_at(public.games, text, text), private.my_whole_game(), private.my_items(), private.has_reached(text),
    private.finish_any_mission(uuid, double precision, double precision),
    private.hold_zone(uuid, double precision, double precision)
from public, anon, authenticated;
revoke execute on function
    public.finish_mission(uuid, double precision, double precision),
    public.hold_zone(uuid, double precision, double precision)
from public, anon;
grant execute on function
    public.finish_mission(uuid, double precision, double precision),
    public.hold_zone(uuid, double precision, double precision)
to authenticated;
