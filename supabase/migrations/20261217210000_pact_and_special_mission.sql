-- Pacte du QG et mission spéciale.
--
-- Pacte : une fois par partie, à un moment tiré au sort, le QG propose à un fugitif un avantage contre une
-- contrepartie. Seul son téléphone connaît l'heure. S'il est capturé ou s'en va avant, un autre est choisi.
-- Mission spéciale : avant le lancement, l'hôte choisit un lieu, une question et sa réponse, à relever sur
-- place. Elle rapporte autant que le coffre-fort. L'hôte, qui connaît la réponse, ne peut pas la donner.

create table public.pacts (
    game_id uuid primary key references public.games (id) on delete cascade,
    user_id uuid references public.game_players (user_id) on delete set null,
    due_at timestamptz not null,
    gain text,
    cost text,
    answered_at timestamptz
);
create index pacts_user_id_idx on public.pacts (user_id);

create table public.special_missions (
    game_id uuid primary key references public.games (id) on delete cascade,
    lat double precision not null,
    lng double precision not null,
    question text not null check (char_length(question) between 3 and 120),
    answer text not null check (char_length(answer) between 1 and 30),
    -- Essais ratés de chaque joueur, pour la partie en cours.
    misses jsonb not null default '{}'
);
alter table public.pacts enable row level security;
alter table public.special_missions enable row level security;
revoke all on public.pacts, public.special_missions from anon, authenticated;

alter table public.missions drop constraint missions_kind_check;
alter table public.missions add constraint missions_kind_check
    check (kind in ('quiet', 'public', 'relay', 'vault', 'patrol', 'special'));
alter table public.missions drop constraint missions_challenge_check;
alter table public.missions add constraint missions_challenge_check
    check (challenge in ('sync', 'sequence', 'signal', 'defuse', 'safe', 'alibi', 'checkpoint', 'question'));

-- Comme avant, et la mission spéciale se gagne comme le coffre-fort.
create or replace function private.my_objects() returns jsonb
language sql stable security definer set search_path = '' as $$
    select jsonb_build_object(
        'voice', private.has_voice(p.game_id, p.role),
        'items', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', i.id, 'kind', i.kind, 'mine', i.picked_by is not distinct from p.user_id,
                'center', jsonb_build_object('lat', i.lat, 'lng', i.lng)
            ) order by i.id), '[]'::jsonb)
            from public.items i
            where i.game_id = p.game_id
                and case
                    when i.picked_by = p.user_id then i.used_at is null and i.kind <> 'talkie'
                    else i.picked_role is distinct from p.role
                        and not i.known_gone
                        and private.is_useful(i.kind, p.role)
                        and not (i.kind = 'talkie' and private.has_voice(p.game_id, p.role))
                end
        ),
        'missions', (
            select coalesce(jsonb_agg(jsonb_build_object(
                'id', m.id, 'kind', m.kind, 'challenge', m.challenge,
                'center', jsonb_build_object('lat', m.lat, 'lng', m.lng)
            ) order by m.id), '[]'::jsonb)
            from public.missions m
            where m.game_id = p.game_id
                and (m.kind <> 'quiet' or p.role = 'fugitive')
                and (m.kind <> 'patrol' or p.role = 'hunter')
                and (m.kind <> 'special' or not exists (
                    select 1 from public.games g where g.id = p.game_id and g.host_id = p.user_id
                ))
                and not exists (
                    select 1 from public.mission_wins w
                    where w.mission_id = m.id and (m.kind in ('public', 'vault', 'special') or w.role = p.role)
                )
        )
    )
    from public.game_players p
    where p.user_id = auth.uid()
$$;

create or replace function private.has_wide_circle(p_game_id uuid, p_user_id uuid, p_index int) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1
        from public.mission_wins w join public.missions m on m.id = w.mission_id
        where m.game_id = p_game_id and w.reveal = p_index
            and (m.kind in ('public', 'vault', 'special') or w.user_id = p_user_id)
    ) or exists (
        select 1
        from public.powers w join public.games g on g.id = w.game_id
        where w.game_id = p_game_id and w.user_id = p_user_id and w.effect = 'blur'
            and private.release_at(g) + make_interval(mins => p_index * g.reveal_minutes)
                between w.used_at and w.until_at
    )
$$;

-- Pacte ------------------------------------------------------------------------------------------

create function private.choose_pact_target(p_game_id uuid) returns void
language sql security definer set search_path = '' as $$
    update public.pacts t
    set user_id = (
        select p.user_id from public.game_players p
        where p.game_id = p_game_id and p.role = 'fugitive' and p.captured_at is null
        order by random() limit 1
    )
    where t.game_id = p_game_id and t.answered_at is null and t.gain is null
$$;

create function private.prepare_surprises() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    delete from public.pacts where game_id = new.id;
    update public.special_missions set misses = '{}' where game_id = new.id;
    delete from public.missions where game_id = new.id and kind = 'special';
    if new.started_at is null then
        return null;
    end if;
    insert into public.pacts (game_id, due_at)
    values (new.id, private.release_at(new) + make_interval(
        secs => new.duration_minutes * 60 * (0.25 + 0.45 * random())
    ));
    perform private.choose_pact_target(new.id);
    insert into public.missions (game_id, kind, challenge, lat, lng)
    select s.game_id, 'special', 'question', s.lat, s.lng from public.special_missions s where s.game_id = new.id;
    return null;
end
$$;
create trigger prepare_surprises after update of started_at on public.games
for each row when ((old.started_at is null) <> (new.started_at is null))
execute function private.prepare_surprises();

-- Une pause décale aussi le pacte.
create function private.shift_pact() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    update public.pacts set due_at = due_at + (new.paused_total - old.paused_total) where game_id = new.id;
    return null;
end
$$;
create trigger shift_pact after update of paused_total on public.games
for each row when (new.paused_total > old.paused_total) execute function private.shift_pact();

create function private.move_pact() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if exists (
        select 1 from public.pacts t where t.game_id = old.game_id and (t.user_id is null or t.user_id = old.user_id)
    ) then
        perform private.choose_pact_target(old.game_id);
    end if;
    return null;
end
$$;
create trigger move_pact after update of captured_at on public.game_players
for each row when (old.captured_at is null and new.captured_at is not null) execute function private.move_pact();
create trigger move_pact_on_leave after delete on public.game_players
for each row execute function private.move_pact();

create function private.has_effect(p_user_id uuid, p_effect text) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.powers w
        where w.user_id = p_user_id and w.effect = p_effect and w.until_at > clock_timestamp()
    )
$$;

-- La trêve protège tous les fugitifs des capacités adverses.
create function private.has_truce(p_game_id uuid, p_role text) returns boolean
language sql stable security definer set search_path = '' as $$
    select p_role = 'fugitive' and exists (
        select 1 from public.powers w
        where w.game_id = p_game_id and w.effect = 'truce' and w.until_at > clock_timestamp()
    )
$$;

create or replace function private.powers_on(p_user_id uuid) returns setof public.powers
language sql stable security definer set search_path = '' as $$
    select w.* from private.all_powers_on(p_user_id) w
    where w.effect not in (
        'lay', 'wire', 'charge', 'chain', 'blast', 'mark', 'retreat', 'decoy', 'hack', 'rally',
        'immune', 'truce', 'tracer', 'cap', 'snitch', 'mute', 'slow'
    ) and not private.has_truce(w.game_id, (select p.role from public.game_players p where p.user_id = p_user_id))
$$;

create or replace function private.traps_on(p_user_id uuid) returns setof public.powers
language sql stable security definer set search_path = '' as $$
    select w.*
    from public.game_players p
    join public.games g on g.id = p.game_id
    join public.powers w on w.game_id = p.game_id
    where p.user_id = p_user_id
        and g.started_at is not null and g.ended_at is null
        and (p.role = 'hunter' or p.captured_at is null)
        and w.until_at > clock_timestamp()
        and not p_user_id = any (w.done)
        and case
            when w.effect = 'lay' then w.user_id = p_user_id
            when w.effect in ('mark', 'retreat') then w.state ->> 'who' = p_user_id::text
            -- Le téléphone de Prank fait marcher son leurre ; ceux d'en face disent s'ils l'ont atteint.
            when w.effect = 'decoy' then w.user_id = p_user_id or w.role <> p.role
            when w.effect in ('wire', 'blast') then w.role <> p.role and not private.is_offline(p_user_id)
                and not private.has_truce(p.game_id, p.role)
            else false
        end
$$;

-- Ce que doit un fugitif qui a accepté un pacte.
create function private.debts_on(p_user_id uuid) returns setof public.powers
language sql stable security definer set search_path = '' as $$
    select w.*
    from public.powers w join public.games g on g.id = w.game_id
    where w.user_id = p_user_id and w.effect in ('tracer', 'cap') and w.until_at > clock_timestamp()
        and g.started_at is not null and g.ended_at is null
$$;

create or replace function private.track(p_user_id uuid) returns jsonb
language sql stable security definer set search_path = '' as $$
    select case when count(*) > 0 then jsonb_build_object(
        'until', private.epoch_ms(max(w.until_at)),
        'every', min(case w.effect when 'sensor' then 15000 when 'lock' then 4000 else 5000 end),
        'trail', bool_or(w.effect = 'trail')
    ) end
    from (
        select * from private.powers_on(p_user_id)
        union all select * from private.traps_on(p_user_id)
        union all select * from private.debts_on(p_user_id)
    ) w
$$;

alter function public.report_position(double precision, double precision, jsonb) rename to report_to_powers;
alter function public.report_to_powers(double precision, double precision, jsonb) set schema private;
create function public.report_position(
    p_lat double precision, p_lng double precision, p_trail jsonb default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_answer jsonb := private.report_to_powers(p_lat, p_lng, p_trail);
    v_power public.powers;
begin
    if v_answer ? 'error' or private.is_out()
        or not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
    then
        return v_answer;
    end if;
    for v_power in select * from private.debts_on(auth.uid()) loop
        -- Traceur : repéré 10 s toutes les 2 min.
        if v_power.effect = 'cap'
            or extract(epoch from clock_timestamp() - v_power.used_at)::numeric % 120 < 10
        then
            perform private.show_caller(
                v_power, 'hunter', p_lat, p_lng, case v_power.effect when 'cap' then 100 else 40 end, null
            );
            v_answer := v_answer || jsonb_build_object('spotted', true);
        end if;
    end loop;
    return v_answer;
end
$$;

-- Immunité : aucun contact n'aboutit. « Temps volé » : le prochain dure 90 s.
create function private.change_contact() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if private.has_effect(new.fugitive_id, 'immune') then
        return null;
    elsif private.has_effect(new.fugitive_id, 'slow') then
        new.expires_at := new.expires_at + interval '30 seconds';
        update public.powers set until_at = clock_timestamp() where user_id = new.fugitive_id and effect = 'slow';
    end if;
    return new;
end
$$;
create trigger change_contact before insert on public.contacts
for each row execute function private.change_contact();

-- Mouchard : chaque pouvoir utilisé montre son auteur.
create function private.snitch() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if private.has_effect(new.user_id, 'snitch') then
        perform private.mark_player(new.game_id, new.user_id, 'hunter', new.user_id, 10);
    end if;
    return null;
end
$$;
create trigger snitch after insert on public.powers
for each row when (new.ultimate is not null and new.role = 'fugitive') execute function private.snitch();

create or replace function public.voice_access() returns jsonb
language sql stable security definer set search_path = '' as $$
    select case
        when private.is_out() then jsonb_build_object('error', 'not_in_game')
        when private.has_effect(auth.uid(), 'mute') then jsonb_build_object('error', 'no_talkie')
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

create function private.add_effect(p_game_id uuid, p_effect text, p_until timestamptz) returns void
language sql security definer set search_path = '' as $$
    insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at)
    values (gen_random_uuid(), p_game_id, auth.uid(), 'fugitive', p_effect, 0, 0, p_until)
$$;

-- Appelé par le téléphone choisi, à l'heure dite. L'offre ne change plus ensuite.
create function public.open_pact() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_pact public.pacts;
    v_gains text[] := array['immune', 'ghost', 'recharge', 'truce', 'spot'];
    v_costs text[] := array['tracer', 'slow', 'cap', 'snitch'];
    v_now timestamptz := clock_timestamp();
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    select t.* into v_pact from public.pacts t where t.game_id = v_game.id and t.user_id = auth.uid();
    if v_pact.game_id is null or private.is_out() or v_pact.answered_at is not null
        or v_now < v_pact.due_at or v_now > v_pact.due_at + interval '90 seconds' or v_now >= private.end_at(v_game)
    then
        return private.refuse();
    end if;

    if v_pact.gain is null then
        if exists (
            select 1 from public.extraction_zones z
            where z.game_id = v_game.id and not z.is_real and not z.ruled_out
        ) and private.has_reached('zones') then
            v_gains := v_gains || 'exit'::text;
        end if;
        if v_game.mode <> 'hidden' then
            if private.has_voice(v_game.id, 'fugitive') then
                v_costs := v_costs || 'mute'::text;
            else
                v_gains := v_gains || 'talkie'::text;
            end if;
        end if;
        if private.has_reveal(v_game, private.next_reveal(v_game)) then
            v_gains := v_gains || 'wide'::text;
        end if;
        v_pact.gain := v_gains[1 + floor(random() * array_length(v_gains, 1))::int];
        -- Les deux s'annuleraient.
        if v_pact.gain <> 'wide' and private.has_reveal(v_game, private.next_reveal(v_game)) then
            v_costs := v_costs || array['bribe', 'precise'];
        end if;
        if exists (
            select 1 from public.game_players p
            where p.game_id = v_game.id and p.role = 'fugitive' and p.captured_at is null and p.user_id <> auth.uid()
        ) then
            v_costs := v_costs || 'traitor'::text;
        end if;
        v_pact.cost := v_costs[1 + floor(random() * array_length(v_costs, 1))::int];
        update public.pacts set gain = v_pact.gain, cost = v_pact.cost where game_id = v_game.id;
    end if;
    return jsonb_build_object(
        'gain', v_pact.gain, 'cost', v_pact.cost,
        'until', private.epoch_ms(v_pact.due_at + interval '90 seconds')
    );
end
$$;

create function public.answer_pact(p_accept boolean) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_game public.games := private.lock_my_game();
    v_pact public.pacts;
    v_now timestamptz := clock_timestamp();
    v_reveal int;
    v_target uuid;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    select t.* into v_pact from public.pacts t where t.game_id = v_game.id and t.user_id = auth.uid();
    if v_pact.gain is null or p_accept is null or private.is_out() or v_pact.answered_at is not null
        -- Le temps que la réponse arrive.
        or v_now > v_pact.due_at + interval '100 seconds' or v_now >= private.end_at(v_game)
    then
        return private.refuse();
    end if;
    update public.pacts set answered_at = v_now where game_id = v_game.id;
    if not p_accept then
        return private.my_items();
    end if;
    v_reveal := private.next_reveal(v_game);

    case v_pact.gain
        when 'immune' then
            perform private.add_effect(v_game.id, 'immune', v_now + interval '3 minutes');
            delete from public.contacts where fugitive_id = auth.uid();
        when 'ghost' then perform private.add_effect(v_game.id, 'offline', v_now + interval '90 seconds');
        when 'truce' then perform private.add_effect(v_game.id, 'truce', v_now + interval '3 minutes');
        when 'spot' then perform private.add_effect(v_game.id, 'spot', v_now + interval '12 seconds');
        when 'recharge' then
            delete from public.powers
            where user_id = auth.uid() and ultimate is not null and until_at <= v_now;
        when 'exit' then
            update public.extraction_zones set ruled_out = true where game_id = v_game.id and not is_real;
        when 'talkie' then
            insert into public.items (game_id, kind, lat, lng, picked_by, picked_role, known_gone)
            values (v_game.id, 'talkie', 0, 0, auth.uid(), 'fugitive', true);
        when 'wide' then
            perform private.add_effect(v_game.id, 'blur', private.release_at(v_game)
                + make_interval(mins => v_reveal * v_game.reveal_minutes) + interval '5 seconds');
    end case;

    case v_pact.cost
        when 'tracer' then perform private.add_effect(v_game.id, 'tracer', v_now + interval '6 minutes');
        when 'cap' then perform private.add_effect(v_game.id, 'cap', v_now + interval '2 minutes');
        when 'snitch' then perform private.add_effect(v_game.id, 'snitch', v_now + interval '5 minutes');
        when 'slow' then perform private.add_effect(v_game.id, 'slow', private.end_at(v_game));
        when 'mute' then perform private.add_effect(v_game.id, 'mute', private.end_at(v_game));
        when 'traitor' then
            select p.user_id into v_target
            from public.game_players p
            where p.game_id = v_game.id and p.role = 'fugitive' and p.captured_at is null and p.user_id <> auth.uid()
            order by random() limit 1;
            if v_target is not null then
                perform private.mark_player(v_game.id, auth.uid(), 'hunter', v_target, 15);
            end if;
        else
            -- Des cercles plus petits, comme avec une balise : une révélation, ou deux pour un pot-de-vin.
            insert into public.items (game_id, kind, lat, lng, picked_role, known_gone, used_at, used_reveal)
            select v_game.id, 'beacon', 0, 0, 'hunter', true, v_now, reveal
            from generate_series(v_reveal, v_reveal + case v_pact.cost when 'bribe' then 1 else 0 end) as reveal;
    end case;
    perform private.tell_team(v_game.id, role, 'items', '{}'::jsonb)
    from unnest(array['hunter', 'fugitive']) as role;
    return private.my_items();
end
$$;

-- Mission spéciale ---------------------------------------------------------------------------------

-- Sans question, la mission est retirée. La réponse n'est jamais renvoyée, même à l'hôte.
create function public.set_special_mission(
    p_lat double precision, p_lng double precision, p_question text, p_answer text
) returns jsonb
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
    elsif v_game.zone is null then
        return jsonb_build_object('error', 'zone_missing');
    elsif p_question is null then
        delete from public.special_missions where game_id = v_game.id;
        return private.publish(v_game.id);
    elsif not private.is_valid_point(jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or not private.is_in_zone(v_game.zone, jsonb_build_object('lat', p_lat, 'lng', p_lng))
        or private.plain_answer(p_answer) = ''
        or char_length(btrim(p_question)) not between 3 and 120 or char_length(btrim(p_answer)) > 30
        or p_question ~ '[[:cntrl:]]'
    then
        return jsonb_build_object('error', 'invalid_settings');
    end if;
    insert into public.special_missions as s (game_id, lat, lng, question, answer)
    values (v_game.id, p_lat, p_lng, btrim(p_question), btrim(p_answer))
    on conflict (game_id) do update
    set lat = excluded.lat, lng = excluded.lng, question = excluded.question, answer = excluded.answer;
    return private.publish(v_game.id);
end
$$;

-- Une nouvelle zone peut laisser la mission dehors.
create function private.drop_outside_mission() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    delete from public.special_missions s
    where s.game_id = new.id
        and not private.is_in_zone(new.zone, jsonb_build_object('lat', s.lat, 'lng', s.lng));
    return null;
end
$$;
create trigger drop_outside_mission after update of zone on public.games
for each row when (new.zone is not null and new.zone is distinct from old.zone)
execute function private.drop_outside_mission();

-- Majuscules, accents, espaces et ponctuation ne comptent pas.
create function private.plain_answer(p_answer text) returns text
language sql immutable set search_path = '' as $$
    select regexp_replace(
        translate(lower(coalesce(p_answer, '')), 'àâäéèêëîïôöùûüç', 'aaaeeeeiioouuuc'), '[^a-z0-9]', '', 'g'
    )
$$;

create function public.answer_special_mission(
    p_id uuid, p_answer text, p_lat double precision, p_lng double precision
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    c_max_misses constant int := 5;
    v_game public.games := private.lock_my_game();
    v_special public.special_missions;
    v_misses int;
begin
    if v_game.id is null then
        return jsonb_build_object('error', 'not_in_game');
    end if;
    select s.* into v_special
    from public.special_missions s join public.missions m on m.game_id = s.game_id and m.kind = 'special'
    where s.game_id = v_game.id and m.id = p_id;
    v_misses := coalesce((v_special.misses ->> auth.uid()::text)::int, 0);
    if v_special.game_id is null or v_game.host_id = auth.uid() or private.is_out()
        or not private.has_reached('missions') or v_misses >= c_max_misses
    then
        return private.refuse();
    elsif private.plain_answer(p_answer) <> private.plain_answer(v_special.answer) then
        update public.special_missions
        set misses = misses || jsonb_build_object(auth.uid()::text, v_misses + 1)
        where game_id = v_game.id;
        return private.my_items() || jsonb_build_object('error', 'wrong_answer');
    end if;
    return private.open_vault(p_id, p_lat, p_lng);
end
$$;

create or replace function public.finish_mission(p_id uuid, p_lat double precision, p_lng double precision) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_kind text := (
        select m.kind from public.missions m join public.game_players p on p.game_id = m.game_id
        where m.id = p_id and p.user_id = auth.uid()
    );
begin
    if not private.has_reached('missions') or v_kind = 'special' or (v_kind = 'patrol' and not exists (
        select 1 from public.game_players p where p.user_id = auth.uid() and p.role = 'hunter'
    )) then
        return private.refuse();
    elsif v_kind = 'vault' then
        return private.open_vault(p_id, p_lat, p_lng);
    end if;
    return private.finish_any_mission(p_id, p_lat, p_lng);
end
$$;

-- Le salon dit seulement qu'une mission spéciale est prête.
alter function private.lobby(uuid) rename to lobby_without_special;
create function private.lobby(p_game_id uuid) returns jsonb
language sql volatile security definer set search_path = '' as $$
    select private.lobby_without_special(p_game_id) || jsonb_build_object(
        'special', exists (select 1 from public.special_missions s where s.game_id = p_game_id)
    )
$$;

alter function private.my_items() rename to my_whole_field;
create function private.my_items() returns jsonb
language sql stable security definer set search_path = '' as $$
    select v.everything || case when private.is_out() or g.started_at is null then '{}'::jsonb
    else jsonb_build_object(
        'voice', (v.everything ->> 'voice')::boolean and not private.has_effect(p.user_id, 'mute'),
        'question', (
            select s.question from public.special_missions s
            where s.game_id = g.id and clock_timestamp() >= private.stage_at(g, 'missions', p.role)
        ),
        'pact_at', (
            select private.epoch_ms(t.due_at) from public.pacts t
            where t.game_id = g.id and t.user_id = p.user_id and t.answered_at is null
                and t.due_at > clock_timestamp() - interval '90 seconds'
        )
    ) end
    from public.game_players p
    join public.games g on g.id = p.game_id
    cross join lateral (select private.my_whole_field() as everything) as v
    where p.user_id = auth.uid()
$$;

revoke execute on function
    private.drop_outside_mission(), private.choose_pact_target(uuid), private.prepare_surprises(), private.shift_pact(), private.move_pact(),
    private.has_effect(uuid, text), private.has_truce(uuid, text), private.debts_on(uuid),
    private.report_to_powers(double precision, double precision, jsonb), private.change_contact(), private.snitch(),
    private.add_effect(uuid, text, timestamptz), private.plain_answer(text),
    private.lobby_without_special(uuid), private.lobby(uuid), private.my_whole_field(), private.my_items()
from public, anon, authenticated;
revoke execute on function
    public.report_position(double precision, double precision, jsonb), public.open_pact(), public.answer_pact(boolean),
    public.set_special_mission(double precision, double precision, text, text),
    public.answer_special_mission(uuid, text, double precision, double precision)
from public, anon;
grant execute on function
    public.report_position(double precision, double precision, jsonb), public.open_pact(), public.answer_pact(boolean),
    public.set_special_mission(double precision, double precision, text, text),
    public.answer_special_mission(uuid, text, double precision, double precision)
to authenticated;
