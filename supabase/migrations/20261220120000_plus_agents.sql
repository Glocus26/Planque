-- Le hasard ne donne un agent de Planque+ qu'à ceux qui l'ont. Le choix à la main n'est limité que par l'app :
-- Planque+ est gratuit, il n'y a rien à protéger ici.
create or replace function private.prepare_agents() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if new.started_at is null then
        delete from public.powers where game_id = new.id;
    elsif old.started_at is null then
        -- Les trois premiers sont ouverts à tous.
        update public.game_players
        set agent = (array['phantom', 'watcher', 'scout', 'rabbit', 'bomber', 'prank'])
            [1 + floor(random() * case when plus then 6 else 3 end)::int]
        where game_id = new.id and agent is null;
    end if;
    return null;
end
$$;
