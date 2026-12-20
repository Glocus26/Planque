// Exécute les migrations dans un Postgres embarqué (PGlite) et vérifie règles et droits.
// Lancer : npm ci && npm test (dans supabase/tests)
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { before, beforeEach, test } from 'node:test';
import { PGlite } from '@electric-sql/pglite';

const migrations = new URL('../migrations/', import.meta.url);
const users = Object.fromEntries(
  Array.from({ length: 42 }, (_, i) => [i + 1, `00000000-0000-4000-8000-${String(i + 1).padStart(12, '0')}`]),
);
let db;

// Ce que Supabase fournit d'origine, réduit à ce que les migrations utilisent.
const supabaseStubs = `
  create role anon; create role authenticated;
  grant usage on schema public to anon, authenticated;
  alter default privileges in schema public grant all on tables to anon, authenticated;
  alter default privileges in schema public grant execute on functions to anon, authenticated;
  create schema auth; grant usage on schema auth to anon, authenticated;
  create table auth.users (id uuid primary key);
  create function auth.uid() returns uuid language sql stable as
    $$ select nullif(current_setting('request.uid', true), '')::uuid $$;
  create schema realtime; grant usage on schema realtime to anon, authenticated;
  create table realtime.messages (id serial, topic text, extension text, payload jsonb, event text, private boolean);
  alter table realtime.messages enable row level security;
  grant select, insert on realtime.messages to authenticated;
  grant usage on all sequences in schema realtime to authenticated;
  create function realtime.topic() returns text language sql stable as
    $$ select nullif(current_setting('realtime.topic', true), '') $$;
  create function realtime.send(payload jsonb, event text, topic text, private boolean) returns void language sql as
    $$ insert into realtime.messages (topic, extension, payload, event, private) values (topic, 'broadcast', payload, event, private) $$;
  create schema cron; create table cron.job (name text, schedule text, command text);
  create function cron.schedule(text, text, text) returns void language sql as $$ insert into cron.job values ($1, $2, $3) $$;
`;

async function as(user, sql, params = [], topic = '') {
  return db.transaction(async (tx) => {
    await tx.query("select set_config('request.uid', $1, true), set_config('realtime.topic', $2, true)", [users[user] ?? '', topic]);
    await tx.exec(`set local role ${user === 'anon' ? 'anon' : 'authenticated'}`);
    return (await tx.query(sql, params)).rows;
  });
}

async function call(user, name, ...args) {
  const places = args.map((_, i) => `$${i + 1}`).join(', ');
  return (await as(user, `select public.${name}(${places}) as result`, args))[0].result;
}

const player = (lobby, user) => lobby.players.find((p) => p.id === users[user]);

before(async () => {
  db = new PGlite();
  await db.exec(supabaseStubs);
  for (const file of readdirSync(migrations).sort()) {
    const sql = readFileSync(new URL(file, migrations), 'utf8').replace('create extension if not exists pg_cron;', '');
    await db.exec(sql);
  }
  for (const id of Object.values(users)) await db.query('insert into auth.users values ($1)', [id]);
});

beforeEach(() => db.exec('delete from public.games; delete from public.failed_joins; delete from realtime.messages;'));

test('crée une partie avec un code lisible, l’hôte en chasseur', async () => {
  const lobby = await call(1, 'create_game', 'Lenny');
  assert.match(lobby.code, /^[A-HJKMNP-Z2-9]{4}$/);
  assert.equal(lobby.host_id, users[1]);
  assert.deepEqual(player(lobby, 1), {
    id: users[1], nickname: 'Lenny', role: 'hunter', ready: false, captured_at: null, catches: 0, agent: null, avatar: null, plus: false, chosen: false,
  });
});

test('rejoint par code, sans tenir compte de la casse, et prévient les membres', async () => {
  const { id, code, version } = await call(1, 'create_game', 'Lenny');
  const lobby = await call(2, 'join_game', code.toLowerCase(), 'Zoé');
  assert.equal(lobby.players.length, 2);
  assert.equal(player(lobby, 2).role, 'fugitive');
  assert.ok(lobby.version > version);
  const [message] = (await db.query('select * from realtime.messages')).rows;
  assert.equal(message.topic, `game:${id}`);
  assert.equal(message.private, true);
  assert.deepEqual(message.payload, lobby);
});

test('refuse les pseudos invalides', async () => {
  for (const name of [null, '', 'a', 'a'.repeat(17), ' Lenny', '<b>x', 'a\nb']) {
    assert.deepEqual(await call(1, 'create_game', name), { error: 'invalid_nickname' });
  }
});

test('bloque après dix codes faux, même avec un bon code ensuite', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  const wrong = code === 'AAAA' ? 'BBBB' : 'AAAA';
  for (let i = 0; i < 10; i++) assert.deepEqual(await call(2, 'join_game', wrong, 'Zoé'), { error: 'not_found' });
  assert.deepEqual(await call(2, 'join_game', code, 'Zoé'), { error: 'too_many_attempts' });
  assert.equal((await call(3, 'join_game', code, 'Sami')).players.length, 2);
});

test('limite la partie à 40 joueurs', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  for (let i = 2; i <= 40; i++) await call(i, 'join_game', code, `Joueur ${i}`);
  assert.deepEqual(await call(41, 'join_game', code, 'Trop tard'), { error: 'game_full' });
  assert.equal((await call(40, 'join_game', code, 'Renommé')).players.length, 40);
});

test('l’hôte qui part est remplacé, la partie vide disparaît', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  await call(2, 'join_game', code, 'Zoé');
  await call(3, 'join_game', code, 'Sami');
  await call(1, 'leave_game');
  assert.equal((await call(2, 'get_lobby')).host_id, users[2]);
  assert.deepEqual(await call(1, 'get_lobby'), { error: 'not_in_game' });
  await call(2, 'leave_game');
  await call(3, 'leave_game');
  assert.equal((await db.query('select * from public.games')).rows.length, 0);
});

test('rejoindre une autre partie quitte la première', async () => {
  await call(1, 'create_game', 'Lenny');
  const other = await call(2, 'create_game', 'Zoé');
  await call(1, 'join_game', other.code, 'Lenny');
  assert.equal((await db.query('select * from public.games')).rows.length, 1);
});

test('chacun change son état prêt, seul l’hôte change le reste', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  await call(2, 'join_game', code, 'Zoé');
  assert.equal(player(await call(2, 'set_ready', true), 2).ready, true);
  for (const [name, ...args] of [
    ['set_player_role', users[1], 'fugitive'],
    ['shuffle_roles'],
    ['kick_player', users[1]],
    ['update_game_settings', 'infected', 30, 5, 5],
  ]) {
    assert.deepEqual(await call(2, name, ...args), { error: 'not_host' }, name);
    assert.deepEqual(await call(3, name, ...args), { error: 'not_in_game' }, name);
  }
  assert.equal(player(await call(1, 'set_player_role', users[2], 'hunter'), 2).role, 'hunter');
  assert.equal((await call(1, 'update_game_settings', 'infected', 30, 5, 5)).settings.mode, 'infected');
  assert.deepEqual(await call(1, 'update_game_settings', 'infected', 9999, 5, 5), { error: 'invalid_settings' });
  assert.equal((await call(1, 'kick_player', users[2])).players.length, 1);
});

test('l’hôte ne touche pas aux joueurs d’une autre partie', async () => {
  await call(1, 'create_game', 'Lenny');
  await call(2, 'create_game', 'Zoé');
  await call(1, 'kick_player', users[2]);
  await call(1, 'set_player_role', users[2], 'fugitive');
  assert.equal(player(await call(2, 'get_lobby'), 2).role, 'hunter');
});

test('tire environ un chasseur pour trois fugitifs', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  const hunters = (lobby) => lobby.players.filter((p) => p.role === 'hunter').length;
  assert.equal(hunters(await call(1, 'shuffle_roles')), 1);
  for (let i = 2; i <= 8; i++) await call(i, 'join_game', code, `Joueur ${i}`);
  assert.equal(hunters(await call(1, 'shuffle_roles')), 2);
});

test('camps : chacun choisit le sien, en Classique et avant le lancement', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  let lobby = await call(2, 'join_game', code, 'Zoé');
  assert.ok(lobby.players.every((p) => !p.chosen));
  lobby = await call(2, 'choose_team', 'hunter');
  assert.equal(player(lobby, 2).role, 'hunter');
  assert.deepEqual(lobby.players.map((p) => p.chosen), [false, true]);
  assert.equal(player(await call(1, 'set_player_role', users[1], 'fugitive'), 1).chosen, true);
  assert.deepEqual(await call(2, 'choose_team', 'arbitre'), { error: 'invalid_settings' });
  assert.deepEqual(await call(3, 'choose_team', 'hunter'), { error: 'not_in_game' });

  assert.ok((await call(1, 'update_game_settings', 'hidden', 45, 5, 5)).players.every((p) => !p.chosen));
  assert.deepEqual(await call(2, 'choose_team', 'hunter'), { error: 'invalid_settings' });
  assert.deepEqual(await call(1, 'shuffle_roles'), { error: 'invalid_settings' });
});

test('tirage : daté pour tous, oublié dès qu’un camp change', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  for (let i = 2; i <= 4; i++) await call(i, 'join_game', code, `Joueur ${i}`);
  const drawn = await call(1, 'shuffle_roles');
  assert.ok(Math.abs(drawn.drawn_at - drawn.server_time) < 1000);
  assert.ok(drawn.players.every((p) => p.chosen));
  assert.equal((await call(2, 'get_lobby')).drawn_at, drawn.drawn_at);
  assert.equal((await call(2, 'choose_team', 'hunter')).drawn_at, null);
});

test('pub : datée pour tous par l’hôte, oubliée au lancement', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  await call(2, 'join_game', code, 'Zoé');
  assert.deepEqual(await call(2, 'play_ad'), { error: 'not_host' });
  assert.deepEqual(await call(3, 'play_ad'), { error: 'not_in_game' });
  await assert.rejects(as('anon', 'select public.play_ad()'), /permission denied/);
  const lobby = await call(1, 'play_ad');
  assert.ok(Math.abs(lobby.ad_at - lobby.server_time - 1000) < 1000);
  assert.equal(lobby.started_at, null);
  assert.equal((await call(2, 'get_lobby')).ad_at, lobby.ad_at);

  await call(1, 'update_game_settings', 'infected', 45, 5, 5, 0, 0);
  await call(1, 'update_zone', { type: 'circle', center: { lat: 48.85, lng: 2.35 }, radius: 500 });
  const started = await call(1, 'start_game', '[]');
  assert.ok(started.started_at);
  assert.equal(started.ad_at, null);
  assert.deepEqual(await call(1, 'play_ad'), { error: 'already_started' });
});

test('infecté : le Patient Zéro tiré au salon le reste au lancement', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  for (let i = 2; i <= 6; i++) await call(i, 'join_game', code, `Joueur ${i}`);
  await call(1, 'update_game_settings', 'infected', 45, 5, 5, 0, 0);
  await call(1, 'update_zone', { type: 'circle', center: { lat: 48.85, lng: 2.35 }, radius: 500 });
  const zero = (lobby) => lobby.players.filter((p) => p.role === 'hunter').map((p) => p.id);
  for (let i = 0; i < 4; i++) {
    const drawn = zero(await call(1, 'shuffle_roles'));
    assert.equal(drawn.length, 1);
    const started = await call(1, 'start_game', '[]');
    assert.deepEqual(zero(started), drawn);
    assert.equal(started.drawn_at, null);
    assert.equal((await call(1, 'stop_game')).drawn_at, null);
  }
});

test('aucun accès direct aux tables ni aux fonctions internes', async () => {
  const { id } = await call(1, 'create_game', 'Lenny');
  for (const table of ['games', 'game_players', 'failed_joins']) {
    await assert.rejects(as(1, `select * from public.${table}`), /permission denied/);
  }
  await assert.rejects(as(1, 'select private.lobby($1)', [id]), /permission denied/);
  await assert.rejects(as(1, 'select private.remove_player($1)', [users[1]]), /permission denied/);
  await assert.rejects(as('anon', "select public.create_game('Lenny')"), /permission denied/);
});

test('canal réservé aux membres, en lecture et présence seulement', async () => {
  const { id, code } = await call(1, 'create_game', 'Lenny');
  await call(2, 'join_game', code, 'Zoé');
  const topic = `game:${id}`;
  const read = (user, on) => as(user, 'select * from realtime.messages', [], on);
  const write = (user, extension) =>
    as(user, 'insert into realtime.messages (topic, extension) values ($1, $2)', [topic, extension], topic);
  assert.equal((await read(2, topic)).length, 1);
  assert.equal((await read(3, topic)).length, 0);
  assert.equal((await read(2, 'game:autre')).length, 0);
  await write(2, 'presence');
  await assert.rejects(write(3, 'presence'), /row-level security/);
  await assert.rejects(write(2, 'broadcast'), /row-level security/);
  await call(2, 'leave_game');
  assert.equal((await read(2, topic)).length, 0);
});

test('le nettoyage supprime les parties de plus de 24 h', async () => {
  await call(1, 'create_game', 'Lenny');
  await call(2, 'create_game', 'Zoé');
  await db.query("update public.games set created_at = now() - interval '25 hours' where host_id = $1", [users[1]]);
  await db.exec((await db.query('select command from cron.job')).rows[0].command);
  assert.deepEqual(await call(1, 'get_lobby'), { error: 'not_in_game' });
  assert.equal((await call(2, 'get_lobby')).players.length, 1);
});

const point = (lat, lng) => ({ lat, lng });
const circle = { type: 'circle', center: point(48.85, 2.35), radius: 500 };
const polygon = { type: 'polygon', points: [point(48.85, 2.35), point(48.86, 2.35), point(48.86, 2.37)] };

test('l’hôte choisit la zone et les membres la reçoivent', async () => {
  const created = await call(1, 'create_game', 'Lenny');
  assert.equal(created.zone, null);
  await call(2, 'join_game', created.code, 'Zoé');
  for (const zone of [circle, polygon]) {
    assert.deepEqual((await call(1, 'update_zone', zone)).zone, zone);
    assert.deepEqual((await call(2, 'get_lobby')).zone, zone);
    const { payload } = (await db.query('select payload from realtime.messages order by id desc limit 1')).rows[0];
    assert.deepEqual(payload.zone, zone);
  }
  assert.deepEqual(await call(2, 'update_zone', circle), { error: 'not_host' });
  assert.deepEqual(await call(3, 'update_zone', circle), { error: 'not_in_game' });
});

test('refuse les zones mal formées ou trop grandes', async () => {
  await call(1, 'create_game', 'Lenny');
  const invalid = [
    null, [], 'cercle', {}, { type: 'carré' },
    { ...circle, radius: 99 }, { ...circle, radius: 3001 }, { ...circle, radius: '500' }, { ...circle, radius: undefined },
    { ...circle, center: point(91, 0) }, { ...circle, center: { lat: 48 } }, { ...circle, center: null }, { ...circle, note: 'x' },
    { type: 'polygon' }, { type: 'polygon', points: 'x' }, { type: 'polygon', points: polygon.points.slice(1) },
    { type: 'polygon', points: Array(41).fill(point(48.85, 2.35)) },
    { type: 'polygon', points: [...polygon.points, { lat: 'a', lng: 2 }] },
    { type: 'polygon', points: [point(48.85, 2.35), point(48.92, 2.35), point(48.86, 2.37)] },
    { type: 'polygon', points: [point(48.85, 2.35), point(48.86, 2.45), point(48.86, 2.37)] },
  ];
  for (const zone of invalid) {
    assert.deepEqual(await call(1, 'update_zone', zone && JSON.stringify(zone)), { error: 'invalid_zone' }, JSON.stringify(zone));
  }
  assert.equal((await call(1, 'get_lobby')).zone, null);
});

/** Partie prête à lancer : joueur 1 hôte et chasseur, joueurs suivants fugitifs. */
async function readyGame(...fugitives) {
  const { id, code } = await call(1, 'create_game', 'Lenny');
  for (const user of fugitives) await call(user, 'join_game', code, `Joueur ${user}`);
  await call(1, 'update_zone', circle);
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 0, 0);
  return { id, code };
}
const ago = (minutes) => db.query(`update public.games set started_at = now() - make_interval(secs => $1)`, [minutes * 60]);
const meters = (a, b) => Math.hypot((a.lat - b.lat) * 111320, (a.lng - b.lng) * 111320 * Math.cos((b.lat * Math.PI) / 180));
const here = point(48.85, 2.35);

test('ne lance la partie qu’avec une zone et deux camps', async () => {
  const { code } = await call(1, 'create_game', 'Lenny');
  assert.deepEqual(await launch(), { error: 'zone_missing' });
  await call(1, 'update_zone', circle);
  assert.deepEqual(await launch(), { error: 'roles_missing' });
  await call(2, 'join_game', code, 'Zoé');
  assert.deepEqual(await call(2, 'start_game'), { error: 'not_host' });
  assert.deepEqual(await launch(), { error: 'places_missing' });
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 0, 0);
  const lobby = await launch();
  assert.ok(Math.abs(lobby.server_time - lobby.started_at) < 5000);
  assert.ok(Math.abs(lobby.server_time - Date.now()) < 5000);
  assert.equal((await launch()).started_at, lobby.started_at);
});

test('une partie lancée est figée et fermée aux nouveaux', async () => {
  const { code } = await readyGame(2);
  await launch();
  assert.deepEqual(await call(3, 'join_game', code, 'Max'), { error: 'already_started' });
  assert.equal(player(await call(2, 'join_game', code, 'Zoé B'), 2).nickname, 'Zoé B');
  await assert.rejects(call(1, 'update_zone', polygon), /lancée/);
  await assert.rejects(call(1, 'set_player_role', users[2], 'hunter'), /lancée/);
  await assert.rejects(call(1, 'update_game_settings', 'classic', 60, 5, 5), /lancée/);

  await call(2, 'set_ready', true);
  const lobby = await call(1, 'stop_game');
  assert.equal(lobby.started_at, null);
  assert.equal(player(lobby, 2).ready, false);
  assert.deepEqual((await call(1, 'update_zone', polygon)).zone, polygon);
});

test('une révélation ne donne qu’un cercle autour du fugitif', async () => {
  await readyGame(2);
  await launch();
  await ago(10.2); // avance 5 min, révélation toutes les 5 min
  const { signatures } = await call(2, 'send_signature', 1, here.lat, here.lng);
  assert.equal(signatures.length, 1);
  assert.equal(signatures[0].player_id, users[2]);
  assert.notDeepEqual(signatures[0].center, here);
  assert.ok(meters(signatures[0].center, here) < signatures[0].radius);
  const sent = (await db.query("select payload from realtime.messages where event = 'signature'")).rows;
  assert.deepEqual(sent.map((r) => r.payload), signatures);
  assert.deepEqual((await call(1, 'get_lobby')).signatures, signatures);

  // Un second envoi ne permet pas de recouper deux cercles.
  assert.deepEqual((await call(2, 'send_signature', 1, here.lat, here.lng)).signatures, signatures);
  assert.equal((await db.query("select 1 from realtime.messages where event = 'signature'")).rows.length, 1);
});

test('refuse les révélations hors de leur créneau ou d’un chasseur', async () => {
  const refused = { error: 'invalid_signature' };
  await readyGame(2);
  assert.deepEqual(await call(2, 'send_signature', 1, here.lat, here.lng), refused);
  await launch();
  const at = async (minutes, user, index) => {
    await ago(minutes);
    return call(user, 'send_signature', index, here.lat, here.lng);
  };
  assert.deepEqual(await at(9.8, 2, 1), refused);
  assert.deepEqual(await at(10.2, 1, 1), refused);
  assert.deepEqual(await at(10.2, 2, 2), refused);
  assert.deepEqual(await at(15.1, 2, 1), refused);
  assert.deepEqual(await at(10.2, 2, 0), refused);
  assert.deepEqual(await at(50.1, 2, 9), refused); // fin de partie à 50 min
  assert.equal((await at(45.1, 2, 8)).signatures[0].index, 8);
  assert.deepEqual(await call(2, 'send_signature', 8, 95, 0), refused);
  assert.deepEqual((await call(1, 'stop_game')).signatures, []);
});

test('le départ d’un fugitif efface sa révélation', async () => {
  await readyGame(2, 3);
  await launch();
  await ago(10.2);
  await call(2, 'send_signature', 1, here.lat, here.lng);
  await call(2, 'leave_game');
  assert.deepEqual((await call(1, 'get_lobby')).signatures, []);
});

// Le nom du canal d'un camp au tour en cours.
async function topic(id, role) {
  const { rows } = await db.query('select team_round from public.games where id = $1', [id]);
  return `team:${id}:${rows[0].team_round}:${role}`;
}

test('un ancien abonnement n’entend plus rien après un changement de camp ou un départ', async () => {
  const { id } = await readyGame(2, 3);
  const before = await topic(id, 'hunter');
  await call(1, 'set_player_role', users[2], 'hunter');
  assert.notEqual(await topic(id, 'hunter'), before);
  await call(1, 'set_player_role', users[2], 'fugitive');
  await launch();
  const playing = await topic(id, 'fugitive');
  assert.equal((await call(2, 'get_lobby')).team_round, Number(playing.split(':')[2]));
  await call(3, 'leave_game');
  assert.notEqual(await topic(id, 'fugitive'), playing);
  assert.equal((await as(2, 'select private.can_use_team($1) as ok', [playing]))[0].ok, false);
  assert.equal((await as(2, 'select private.can_use_team($1) as ok', [await topic(id, 'fugitive')]))[0].ok, true);
});

test('chaque camp a son canal, seulement pendant la partie', async () => {
  const { id } = await readyGame(2);
  const send = async (user, role) =>
    as(user, "insert into realtime.messages (topic, extension) values ('x', 'broadcast')", [], await topic(id, role));
  const read = async (user, role) => as(user, 'select * from realtime.messages', [], await topic(id, role));
  await assert.rejects(send(1, 'hunter'), /row-level security/);
  await launch();
  await send(1, 'hunter');
  assert.ok((await read(1, 'hunter')).length > 0);
  await assert.rejects(send(1, 'fugitive'), /row-level security/);
  await assert.rejects(send(2, 'hunter'), /row-level security/);
  await assert.rejects(send(3, 'hunter'), /row-level security/);
  assert.equal((await read(2, 'hunter')).length, 0);
});

test('vocal : un salon commun avant le lancement, puis un par camp et par manche', async () => {
  const lobby = await call(1, 'create_game', 'Lenny');
  await call(2, 'join_game', lobby.code, 'Maya');
  const shared = await call(1, 'voice_access');
  assert.deepEqual(shared, { room: `lobby:${lobby.id}`, identity: users[1] });
  assert.equal((await call(2, 'voice_access')).room, shared.room);

  const start = async (time) => {
    await db.query('update public.games set started_at = null where id = $1', [lobby.id]);
    await db.query('update public.games set started_at = to_timestamp($2) where id = $1', [lobby.id, time]);
  };
  await start(1000);
  const hunter = (await call(1, 'voice_access')).room;
  assert.match(hunter, new RegExp(`^team:${lobby.id}:1000000:\\d+:hunter$`));
  assert.match((await call(2, 'voice_access')).room, new RegExp(`^team:${lobby.id}:1000000:\\d+:fugitive$`));
  await start(2000);
  assert.notEqual((await call(1, 'voice_access')).room, hunter);
});

test('vocal : rien sans partie ni sans compte', async () => {
  assert.deepEqual(await call(3, 'voice_access'), { error: 'not_in_game' });
  await assert.rejects(call('anon', 'voice_access'), /permission denied/);
});

const places = (count) =>
  Array.from({ length: count }, (_, i) => point(48.848 + (i % 20) * 0.0002, 2.35 + Math.floor(i / 20) * 0.0004));
/** Sans objet ni mission : seulement les trois zones d’extraction. */
const launch = () => call(1, 'start_game', JSON.stringify(places(3)));
/** Partie lancée avec 18 objets : 1 et 3 chasseurs, 2 et 4 fugitifs, chasseurs lâchés depuis 1 min. */
async function itemGame(minutes = 6) {
  const { id } = await readyGame(2, 3, 4);
  await call(1, 'set_player_role', users[3], 'hunter');
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 18, 6);
  const lobby = await call(1, 'start_game', JSON.stringify(places(27)));
  assert.ok(lobby.started_at, JSON.stringify(lobby));
  await ago(minutes);
  return id;
}
const stored = async (kind) => (await db.query('select * from public.items where kind = $1 order by id', [kind])).rows;
const pick = (user, item) => call(user, 'pick_item', item.id, item.lat, item.lng);
const ids = (answer) => answer.items.map((i) => i.id);
const probe = (n) => `10000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
const events = async (event) =>
  (await db.query('select topic, payload from realtime.messages where event = $1 order by id', [event])).rows;

test('objets : le serveur tire leur contenu, dans la zone seulement', async () => {
  await readyGame(2);
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 12, 6);
  const missing = { error: 'places_missing' };
  for (const wrong of [places(20), places(101), 'x', [...places(21), point(48.9, 2.35)], [...places(21), { lat: 'a' }]]) {
    assert.deepEqual(await call(1, 'start_game', JSON.stringify(wrong)), missing);
  }
  assert.equal((await call(1, 'start_game', JSON.stringify(places(30)))).settings.items, 12);
  const { rows } = await db.query('select kind, count(*)::int as n from public.items group by kind');
  const counts = Object.fromEntries(rows.map((r) => [r.kind, r.n]));
  assert.equal(counts.talkie, 2);
  assert.equal(Object.values(counts).reduce((a, b) => a + b), 12);
  for (const kind of ['radar', 'compass', 'jammer', 'beacon', 'camera', 'wanted']) assert.ok(counts[kind] >= 1, kind);
  await call(1, 'stop_game');
  assert.equal((await db.query('select 1 from public.items')).rows.length, 0);
});

test('objets : chaque camp ne voit que les siens', async () => {
  await itemGame();
  const kinds = async (user) => [...new Set((await call(user, 'get_items')).items.map((i) => i.kind))].sort();
  assert.deepEqual(await kinds(1), ['beacon', 'camera', 'compass', 'radar', 'talkie', 'wanted']);
  assert.deepEqual(await kinds(2), ['compass', 'jammer', 'radar', 'talkie']);
  assert.deepEqual(await call(5, 'get_items'), { error: 'not_in_game' });
  await assert.rejects(as(1, 'select * from public.items'), /permission denied/);
  await assert.rejects(as(1, 'select * from public.probes'), /permission denied/);
});

test('objets : un ramassage reste secret pour l’autre camp jusqu’à ce qu’il passe', async () => {
  const id = await itemGame();
  const [radar] = await stored('radar');
  await db.exec('delete from realtime.messages');
  const answer = await pick(2, radar);
  assert.equal(answer.picked, 'radar');
  assert.equal(answer.items.find((i) => i.id === radar.id).mine, true);
  assert.deepEqual((await events('items')).map((m) => m.topic), [await topic(id, 'fugitive')]);
  assert.equal((await db.query('select 1 from realtime.messages')).rows.length, 1);

  assert.ok(!ids(await call(4, 'get_items')).includes(radar.id));
  assert.ok(ids(await call(1, 'get_items')).includes(radar.id));
  const late = await pick(1, radar);
  assert.equal(late.gone, 'radar');
  assert.ok(!ids(late).includes(radar.id));
  assert.ok(!ids(await call(3, 'get_items')).includes(radar.id));
});

test('objets : refuse de loin, trop tôt, trop tard ou pour l’autre camp', async () => {
  await itemGame();
  const [radar] = await stored('radar');
  const [jammer] = await stored('jammer');
  assert.equal((await call(2, 'pick_item', radar.id, radar.lat + 0.001, radar.lng)).error, 'unavailable');
  assert.equal((await pick(1, jammer)).error, 'unavailable');
  await ago(4);
  assert.equal((await pick(1, radar)).error, 'unavailable');
  assert.equal((await pick(2, radar)).error, 'unavailable');
  await ago(6);
  assert.equal((await pick(2, radar)).picked, 'radar');
  await ago(51);
  assert.equal((await pick(2, jammer)).error, 'unavailable');
});

test('talkie : ouvre le vocal à tout le camp, et à lui seul', async () => {
  await itemGame();
  assert.deepEqual(await call(2, 'voice_access'), { error: 'no_talkie' });
  assert.equal((await call(2, 'get_items')).voice, false);
  const talkies = await stored('talkie');
  const answer = await pick(2, talkies[0]);
  assert.equal(answer.voice, true);
  assert.ok(!answer.items.some((i) => i.kind === 'talkie'));
  assert.match((await call(4, 'voice_access')).room, /fugitive$/);
  assert.deepEqual(await call(1, 'voice_access'), { error: 'no_talkie' });
  // Un camp ne prive pas l'autre du second talkie.
  assert.equal((await pick(4, talkies[1])).error, 'unavailable');
  assert.equal((await pick(1, talkies[1])).picked, 'talkie');
  // Il reste acquis si le porteur s'en va.
  await call(2, 'leave_game');
  assert.match((await call(4, 'voice_access')).room, /fugitive$/);
});

test('radar : un cercle par adversaire proche, jamais sa position', async () => {
  const id = await itemGame();
  const [radar] = await stored('radar');
  await pick(1, radar);
  assert.equal((await call(3, 'use_item', radar.id, probe(1), here.lat, here.lng)).error, 'unavailable');
  const used = await call(1, 'use_item', radar.id, probe(1), here.lat, here.lng);
  assert.ok(!ids(used).includes(radar.id));
  assert.deepEqual(await events('probe'), [{ topic: await topic(id, 'fugitive'), payload: { id: probe(1) } }]);

  const near = point(48.851, 2.35);
  await call(3, 'answer_probe', probe(1), near.lat, near.lng); // même camp
  await call(5, 'answer_probe', probe(1), near.lat, near.lng); // hors partie
  await call(4, 'answer_probe', probe(1), 48.86, 2.35); // trop loin
  assert.equal((await events('contact')).length, 0);
  await call(2, 'answer_probe', probe(1), near.lat, near.lng);
  await call(2, 'answer_probe', probe(1), near.lat, near.lng);
  const contacts = await events('contact');
  assert.equal(contacts.length, 1);
  assert.equal(contacts[0].topic, await topic(id, 'hunter'));
  assert.notDeepEqual(contacts[0].payload.center, near);
  assert.ok(meters(contacts[0].payload.center, near) < contacts[0].payload.radius);
});

test('boussole : seulement la direction du plus proche, et pas après coup', async () => {
  await itemGame();
  const [first, second] = await stored('compass');
  await pick(2, first);
  await pick(2, second);
  await call(2, 'use_item', first.id, probe(1), here.lat, here.lng);
  await call(1, 'answer_probe', probe(1), 48.86, 2.35); // nord, loin
  await call(3, 'answer_probe', probe(1), 48.85, 2.345); // ouest, plus près
  assert.deepEqual((await events('heading')).map((m) => m.payload), [
    { probe: probe(1), bearing: 0 },
    { probe: probe(1), bearing: 270 },
  ]);
  await call(2, 'use_item', second.id, probe(2), here.lat, here.lng);
  await db.exec("update public.probes set created_at = created_at - interval '21 seconds'");
  await call(1, 'answer_probe', probe(2), 48.86, 2.35);
  assert.equal((await events('heading')).length, 2);
  // La position de celui qui cherche ne reste pas dans la base.
  await db.exec("update public.probes set created_at = created_at - interval '31 seconds'");
  for (const { command } of (await db.query('select command from cron.job')).rows) await db.exec(command);
  assert.equal((await db.query('select 1 from public.probes')).rows.length, 0);
});

test('balise et brouilleur : ne changent que la prochaine révélation', async () => {
  await itemGame();
  const [beacon, spare] = await stored('beacon');
  const [jammer] = await stored('jammer');
  await pick(1, beacon);
  await pick(3, spare);
  await pick(2, jammer);
  assert.equal((await call(1, 'use_item', beacon.id, null, null, null)).error, undefined);
  assert.equal((await call(3, 'use_item', spare.id, null, null, null)).error, 'already_active');
  assert.equal((await call(2, 'use_item', jammer.id, null, null, null)).error, undefined);

  const circleOf = async (user, index) =>
    (await call(user, 'send_signature', index, here.lat, here.lng)).signatures.find((s) => s.player_id === users[user]);
  await ago(10.2);
  const jammed = await circleOf(2, 1);
  const precise = await circleOf(4, 1);
  assert.ok(meters(jammed.center, here) > 290);
  assert.equal(precise.radius, 75);
  assert.ok(meters(precise.center, here) < 75);
  await ago(15.2);
  const normal = await circleOf(2, 2);
  assert.equal(normal.radius, 150);
  assert.ok(meters(normal.center, here) < 150);

  await ago(47);
  assert.equal((await call(3, 'use_item', spare.id, null, null, null)).error, 'no_reveal_left');
});

const missions = async (kind) => (await db.query('select * from public.missions where kind = $1 order by id', [kind])).rows;
const finish = (user, mission) => call(user, 'finish_mission', mission.id, mission.lat, mission.lng);
const missionIds = async (user) => (await call(user, 'get_items')).missions.map((m) => m.id);

test('missions : réparties, et la discrète cachée aux chasseurs', async () => {
  await itemGame(13);
  const kinds = async (user) => (await call(user, 'get_items')).missions.map((m) => m.kind).sort();
  assert.deepEqual(await kinds(1), ['public', 'public', 'relay', 'vault']);
  assert.deepEqual(await kinds(2), ['public', 'public', 'quiet', 'quiet', 'relay', 'vault']);
  for (const { challenge } of await missions('relay')) assert.equal(challenge, 'signal');
  // Jamais au même endroit qu'un objet.
  const { rows } = await db.query('select 1 from public.items i join public.missions m using (lat, lng)');
  assert.equal(rows.length, 0);
  for (const table of ['missions', 'mission_wins']) {
    await assert.rejects(as(1, `select * from public.${table}`), /permission denied/);
  }
  await call(1, 'stop_game');
  assert.equal((await db.query('select 1 from public.missions')).rows.length, 0);
});

test('missions : refuse de loin, trop tôt, trop tard ou pour l’autre camp', async () => {
  await itemGame();
  const [quiet, other] = await missions('quiet');
  const [relay] = await missions('relay');
  assert.equal((await finish(1, quiet)).error, 'unavailable');
  assert.equal((await call(2, 'finish_mission', quiet.id, quiet.lat + 0.001, quiet.lng)).error, 'unavailable');
  assert.deepEqual(await finish(5, relay), { error: 'not_in_game' });
  await ago(4);
  assert.equal((await finish(1, relay)).error, 'unavailable');
  await ago(46);
  assert.equal((await finish(2, quiet)).error, 'no_reveal_left');
  assert.ok((await missionIds(2)).includes(quiet.id));
  await ago(51);
  assert.equal((await finish(2, other)).error, 'unavailable');
});

test('mission discrète : agrandit un cercle par réussite, sans prévenir les chasseurs', async () => {
  const id = await itemGame(13);
  const [first, second] = await missions('quiet');
  await db.exec('delete from realtime.messages');
  assert.equal((await finish(2, first)).reward, 'wide');
  assert.equal((await finish(2, second)).reward, 'wide');
  assert.equal((await finish(4, first)).error, 'unavailable');
  const { rows } = await db.query('select distinct topic from realtime.messages');
  assert.deepEqual(rows.map((r) => r.topic), [await topic(id, 'fugitive')]);

  const radius = async (user, index) =>
    (await call(user, 'send_signature', index, here.lat, here.lng)).signatures.find((s) => s.player_id === users[user]).radius;
  await ago(15.2);
  assert.equal(await radius(2, 2), 300);
  assert.equal(await radius(4, 2), 150);
  await ago(20.2);
  assert.equal(await radius(2, 3), 300);
  await ago(25.2);
  assert.equal(await radius(2, 4), 150);
});

test('mission publique : au premier camp, et les deux l’apprennent', async () => {
  const id = await itemGame(13);
  const [first, second] = await missions('public');
  assert.equal((await finish(1, first)).reward, 'scan');
  assert.equal((await finish(2, first)).error, 'unavailable');
  assert.deepEqual((await events('mission')).map((m) => m.topic).sort(), [await topic(id, 'fugitive'), await topic(id, 'hunter')]);
  assert.ok(!(await missionIds(2)).includes(first.id));

  const [{ payload }] = await events('probe');
  const far = point(48.86, 2.35);
  await call(2, 'answer_probe', payload.id, far.lat, far.lng);
  const [contact] = await events('contact');
  assert.equal(contact.topic, await topic(id, 'hunter'));
  assert.equal(contact.payload.radius, 150);
  assert.ok(meters(contact.payload.center, far) < 150);

  // Côté fugitif, tout le camp est protégé, et un brouilleur reste loin du grand cercle.
  assert.equal((await finish(2, second)).reward, 'team_wide');
  const [jammer] = await stored('jammer');
  await pick(4, jammer);
  await call(4, 'use_item', jammer.id, null, null, null);
  await ago(15.2);
  const { signatures } = await call(4, 'send_signature', 2, here.lat, here.lng);
  assert.equal(signatures[0].radius, 300);
  assert.ok(meters(signatures[0].center, here) > 590);
});

test('relais : un objet par camp, secret pour l’autre', async () => {
  await itemGame(13);
  const [relay] = await missions('relay');
  const won = await finish(1, relay);
  assert.ok(['radar', 'compass'].includes(won.reward));
  assert.deepEqual(won.items.filter((i) => i.mine).map((i) => i.kind), [won.reward]);
  assert.equal((await finish(3, relay)).error, 'unavailable');
  const prize = won.items.find((i) => i.mine).id;
  for (const user of [2, 3]) assert.ok(!ids(await call(user, 'get_items')).includes(prize));
  assert.ok((await missionIds(2)).includes(relay.id));
  assert.ok((await finish(2, relay)).reward);
});

/** Partie classique lancée : 1 et 3 chasseurs, 2 et 4 fugitifs, sans objet ni mission. */
async function huntGame(minutes = 6, mode = 'classic') {
  const { id } = await readyGame(2, 3, 4);
  await call(1, 'set_player_role', users[3], 'hunter');
  await call(1, 'update_game_settings', mode, 45, 5, 5, 0, 0);
  await launch();
  await ago(minutes);
  return id;
}
const items = (user) => call(user, 'get_items');
/** Le chasseur cherche un contact, le fugitif répond de là où il est. */
async function touch(hunter, fugitive, n, at = here) {
  assert.equal((await call(hunter, 'start_contact', probe(n), here.lat, here.lng)).error, undefined);
  await call(fugitive, 'answer_probe', probe(n), at.lat, at.lng);
  return (await items(fugitive)).contacts[0]?.code;
}
const noPause = () => db.exec("update public.probes set created_at = created_at - interval '11 seconds'");

test('capture : contact à portée, puis le code du fugitif', async () => {
  const id = await huntGame();
  assert.equal((await call(2, 'start_contact', probe(1), here.lat, here.lng)).error, 'unavailable');
  assert.equal((await call(1, 'capture', '0000')).error, 'no_contact');
  assert.equal(await touch(1, 2, 1, point(48.8506, 2.35)), undefined); // 67 m
  assert.equal((await call(1, 'start_contact', probe(2), here.lat, here.lng)).error, 'unavailable'); // trop tôt
  await noPause();

  const code = await touch(1, 2, 3, point(48.8503, 2.35));
  assert.match(code, /^\d{4}$/);
  assert.deepEqual((await events('touch')).map((m) => m.topic).sort(), [await topic(id, 'fugitive'), await topic(id, 'hunter')]);
  const [seen] = (await items(1)).contacts;
  assert.equal(seen.player_id, users[2]);
  assert.equal(seen.code, null); // jamais donné au chasseur
  assert.deepEqual((await items(4)).contacts, []);
  assert.equal((await call(3, 'capture', code)).error, 'no_contact');

  const wrong = code === '1234' ? '4321' : '1234';
  assert.equal((await call(1, 'capture', wrong)).error, 'wrong_code');
  assert.equal((await call(1, 'capture', code)).captured, users[2]);
  const lobby = await call(1, 'get_lobby');
  assert.equal(player(lobby, 1).catches, 1);
  assert.ok(player(lobby, 2).captured_at);
  assert.equal(player(lobby, 2).role, 'fugitive');
  assert.equal(lobby.winner, null);

  // Hors jeu : ni position de l'équipe, ni action, ni révélation.
  assert.deepEqual((await as(2, 'select private.can_use_team($1) as ok', [await topic(id, 'fugitive')]))[0], { ok: false });
  assert.equal((await as(4, 'select private.can_use_team($1) as ok', [await topic(id, 'fugitive')]))[0].ok, true);
  await ago(10.2);
  assert.equal((await call(2, 'send_signature', 1, here.lat, here.lng)).error, 'invalid_signature');

  await noPause();
  const last = await touch(1, 4, 4);
  await call(1, 'capture', last);
  const over = await call(2, 'get_lobby');
  assert.equal(over.winner, 'hunter');
  assert.ok(over.ended_at);
  const back = await call(1, 'stop_game');
  assert.equal(back.winner, null);
  assert.deepEqual([player(back, 2).captured_at, player(back, 1).catches], [null, 0]);
});

test('capture : cinq essais et soixante secondes', async () => {
  await huntGame();
  const code = await touch(1, 2, 1);
  const wrong = code === '1234' ? '4321' : '1234';
  for (let i = 0; i < 5; i++) assert.equal((await call(1, 'capture', wrong)).error, 'wrong_code');
  assert.equal((await call(1, 'capture', code)).error, 'no_contact');
  // Un nouveau contact garde le même code et les mêmes essais.
  await noPause();
  assert.equal(await touch(1, 2, 2), code);
  assert.equal((await call(1, 'capture', code)).error, 'no_contact');
  // Un autre chasseur a les siens, tant que le contact dure.
  assert.equal(await touch(3, 2, 3), code);
  await db.exec("update public.contacts set expires_at = clock_timestamp() - interval '1 second'");
  assert.equal((await call(3, 'capture', code)).error, 'no_contact');
});

test('triche : l’hôte capture un fugitif sans contact, et lui seul', async () => {
  const id = await huntGame();
  assert.deepEqual(await call(3, 'force_capture', users[2]), { error: 'not_host' });
  for (const wrong of [users[3], users[9]]) {
    assert.deepEqual(await call(1, 'force_capture', wrong), { error: 'not_fugitive' });
  }
  await assert.rejects(call('anon', 'force_capture', users[2]), /permission denied/);

  await call(1, 'pause_game');
  assert.equal(player(await call(1, 'force_capture', users[2]), 2).captured_at, null);
  await call(1, 'resume_game');

  await touch(1, 2, 1);
  const lobby = await call(1, 'force_capture', users[2]);
  assert.ok(player(lobby, 2).captured_at);
  assert.equal(player(lobby, 1).catches, 0);
  assert.equal(lobby.winner, null);
  assert.deepEqual((await items(1)).contacts, []);
  assert.deepEqual((await as(2, 'select private.can_use_team($1) as ok', [await topic(id, 'fugitive')]))[0], { ok: false });
  assert.deepEqual(await call(1, 'force_capture', users[2]), { error: 'not_fugitive' });
  assert.equal((await call(1, 'force_capture', users[4])).winner, 'hunter');
});

test('triche : un hôte capturé arbitre encore, mais seulement en Classique', async () => {
  await huntGame();
  await db.query('update public.games set host_id = $1', [users[2]]);
  await call(1, 'capture', await touch(1, 2, 1));
  assert.ok(player(await call(2, 'force_capture', users[4]), 4).captured_at);

  await db.exec('delete from public.games');
  await huntGame(6, 'infected');
  const infected = await call(1, 'get_lobby');
  const prey = infected.players.find((p) => p.role === 'fugitive' && p.id !== users[1]);
  assert.ok((await call(1, 'force_capture', prey.id)).players.every((p) => !p.captured_at));

  await db.exec('delete from public.games');
  const { fugitives } = await hiddenGame();
  const lobby = await call(1, 'force_capture', users[fugitives.find((user) => user !== 1)]);
  assert.ok(lobby.players.every((p) => p.role === null && !p.captured_at));
  await assert.rejects(as(1, 'select private.force_capture(null)'), /permission denied/);
});

const be = (user, at) => call(user, 'signal_presence', at.lat, at.lng);
const close = point(48.8503, 2.35); // 33 m
const touches = async () => (await events('touch')).length;

test('contact automatique : dès que les deux camps sont à portée, sans dire où', async () => {
  const id = await huntGame();
  assert.deepEqual(await be(1, here), {});
  assert.deepEqual(await be(3, close), {}); // deux chasseurs
  await be(2, point(48.8506, 2.35)); // 67 m de 1, 33 m de 3
  assert.deepEqual((await items(2)).contacts.map((c) => c.player_id), [users[3]]);
  assert.deepEqual((await items(1)).contacts, []);
  assert.deepEqual(await be(2, close), {});
  assert.deepEqual((await items(2)).contacts.map((c) => c.player_id).sort(), [users[1], users[3]]);
  const [{ code }] = (await items(2)).contacts;
  assert.match(code, /^\d{4}$/);
  assert.equal((await items(1)).contacts[0].code, null);
  const heard = await events('touch');
  assert.ok(heard.every((m) => Object.keys(m.payload).length === 0));
  assert.deepEqual([...new Set(heard.map((m) => m.topic))].sort(), [await topic(id, 'fugitive'), await topic(id, 'hunter')]);
  assert.equal((await call(1, 'capture', code)).captured, users[2]);
  await be(1, here);
  await be(2, here); // hors jeu
  assert.deepEqual((await items(1)).contacts, []);
});

test('contact automatique : se prolonge tant qu’ils sont proches, mais pas sans essais', async () => {
  await huntGame();
  await be(1, here);
  await be(2, here);
  const [first] = (await items(2)).contacts;
  const told = await touches();
  await be(1, here);
  await be(2, here);
  assert.equal(await touches(), told);
  const shorten = (seconds) =>
    db.query("update public.contacts set expires_at = clock_timestamp() + make_interval(secs => $1)", [seconds]);
  await shorten(10);
  await be(1, here);
  const [second] = (await items(2)).contacts;
  assert.equal(second.code, first.code);
  assert.ok(second.expires_at > Date.now() + 50_000);

  const wrong = first.code === '1234' ? '4321' : '1234';
  for (let i = 0; i < 5; i++) await call(1, 'capture', wrong);
  await shorten(10);
  await be(1, here);
  assert.ok((await items(2)).contacts[0].expires_at < Date.now() + 20_000);
  await shorten(-1);
  await db.exec("update public.contacts set code = 'vieux'");
  await be(1, here);
  assert.equal((await call(1, 'capture', (await items(2)).contacts[0].code)).captured, users[2]);
});

test('contact automatique : ni avant le départ, ni immunisé, ni avec une vieille position, ni en Rôle caché', async () => {
  const id = await huntGame(3);
  const meet = async () => { await be(2, here); await be(1, here); return (await items(1)).contacts.length; };
  assert.equal(await meet(), 0);
  await ago(6);
  await db.query(
    "insert into public.powers (id, game_id, user_id, role, effect, lat, lng, until_at) values ($1, $2, $3, 'fugitive', 'immune', 0, 0, now() + interval '3 minutes')",
    [probe(900), id, users[2]],
  );
  assert.equal(await meet(), 0);
  assert.equal(await touches(), 0);
  await db.exec('delete from public.powers');
  await call(1, 'pause_game');
  await be(2, here);
  await be(1, here);
  await call(1, 'resume_game');
  assert.deepEqual((await items(1)).contacts, []);
  await db.exec("update public.presences set seen_at = seen_at - interval '91 seconds'");
  await be(1, here);
  assert.deepEqual((await items(1)).contacts, []);
  assert.equal(await meet(), 1);
  await assert.rejects(as(1, 'select * from public.presences'), /permission denied/);

  await db.exec('delete from public.games');
  const { hunter, fugitives } = await hiddenGame();
  await be(fugitives[0], here);
  assert.deepEqual(await be(hunter, here), {});
  assert.deepEqual((await items(hunter)).contacts, []);
});

test('infecté : un seul chasseur au départ, et chaque capturé le devient', async () => {
  const id = await huntGame(6, 'infected');
  const { players, zones } = { ...(await call(1, 'get_lobby')), ...(await items(1)) };
  assert.deepEqual(zones, []);
  const number = (p) => Number(Object.keys(users).find((n) => users[n] === p.id));
  const hunters = players.filter((p) => p.role === 'hunter');
  assert.equal(hunters.length, 1);
  const zero = number(hunters[0]);
  const prey = players.filter((p) => p.role === 'fugitive').map(number);
  let n = 1;
  for (const victim of prey) {
    await noPause();
    await call(zero, 'capture', await touch(zero, victim, n++));
    assert.equal((await as(victim, 'select private.can_use_team($1) as ok', [await topic(id, 'hunter')]))[0].ok, true);
  }
  const over = await call(1, 'get_lobby');
  assert.equal(over.winner, 'hunter');
  assert.ok(over.players.every((p) => p.role === 'hunter'));
  assert.equal((await call(1, 'stop_game')).players.filter((p) => p.role === 'hunter').length, 1);
  await assert.rejects(db.query("update public.games set started_at = now(); update public.game_players set role = 'hunter'"));
});

test('fin de partie : le départ du dernier joueur d’un camp donne la victoire à l’autre', async () => {
  await huntGame();
  await call(2, 'leave_game');
  assert.equal((await call(1, 'get_lobby')).winner, null);
  await call(4, 'leave_game');
  assert.equal((await call(1, 'get_lobby')).winner, 'hunter');
  await db.exec('delete from public.games');
  await huntGame();
  await call(1, 'leave_game');
  await call(3, 'leave_game');
  assert.equal((await call(2, 'get_lobby')).winner, 'fugitive');
});

const zoneRows = async () => (await db.query('select * from public.extraction_zones order by is_real desc, id')).rows;
const hold = (user, zone) => call(user, 'hold_zone', zone.id, zone.lat, zone.lng);
const tenSeconds = () =>
  db.exec("update public.extraction_zones set held_at = held_at - interval '10 seconds', contested_at = contested_at - interval '10 seconds'");

test('extraction : fermée avant la moitié de la chasse, gagnée en tenant la vraie zone', async () => {
  const id = await huntGame(20);
  const [real, fake] = await zoneRows();
  assert.equal((await items(2)).zones.length, 3);
  assert.ok((await items(2)).zones.every((z) => !('is_real' in z) && !z.ruled_out));
  assert.equal((await hold(2, real)).error, 'unavailable');
  await ago(30);
  assert.equal((await call(2, 'hold_zone', real.id, here.lat + 0.01, here.lng)).error, 'unavailable');

  // La fausse zone se comporte comme la vraie, puis se trahit, pour les fugitifs seulement.
  await hold(2, fake);
  for (let i = 0; i < 3; i++) { await tenSeconds(); await hold(2, fake); }
  assert.deepEqual((await items(4)).zones.filter((z) => z.ruled_out).map((z) => z.id), [fake.id]);
  assert.ok((await items(1)).zones.every((z) => !z.ruled_out));
  const heard = await events('extraction');
  const hunters = await topic(id, 'hunter');
  assert.ok(heard.filter((m) => m.topic === hunters).every((m) => !m.payload.zone_id));

  await hold(2, real);
  for (let i = 0; i < 6; i++) { await tenSeconds(); await hold(i % 2 ? 2 : 4, real); }
  const at = async () => (await events('extraction')).at(-1).payload;
  assert.equal((await at()).percent, 50);
  // Un chasseur présent bloque la jauge.
  await hold(1, real);
  await tenSeconds(); await hold(2, real);
  assert.deepEqual([(await at()).percent, (await at()).contested], [50, true]);
  await tenSeconds(); await tenSeconds(); await hold(2, real); // trop espacé ou encore contesté
  for (let i = 0; i < 6; i++) { await tenSeconds(); await hold(2, real); }
  const over = await call(1, 'get_lobby');
  assert.equal(over.winner, 'fugitive');
  assert.equal((await hold(2, real)).error, 'unavailable');
});

test('missions : réussir une discrète ou une publique écarte une fausse zone', async () => {
  await itemGame(21);
  const [first, second] = await missions('quiet');
  const [relay] = await missions('relay');
  const ruledOut = async () => (await db.query('select is_real from public.extraction_zones where ruled_out')).rows;
  assert.equal((await finish(2, relay)).clue, undefined);
  const won = await finish(2, first);
  assert.equal(won.clue, true);
  assert.equal(won.zones.filter((z) => z.ruled_out).length, 1);
  assert.equal((await finish(4, second)).clue, true);
  const [third] = await missions('public');
  assert.equal((await finish(4, third)).clue, undefined); // il ne reste que la vraie
  assert.deepEqual(await ruledOut(), [{ is_real: false }, { is_real: false }]);
});

test('captures : tables et anciennes fonctions inaccessibles', async () => {
  await huntGame();
  for (const table of ['contacts', 'extraction_zones']) {
    await assert.rejects(as(1, `select * from public.${table}`), /permission denied/);
  }
  for (const call of ['my_items()', "start_game('[]')", "pick_item(null, 0, 0)", 'is_out()', 'check_end(null)', 'refuse()']) {
    await assert.rejects(as(1, `select private.${call}`), /permission denied/, call);
  }
});

// Agents ------------------------------------------------------------------------------------------

// Joueurs 1 et 3 chasseurs, 2 et 4 fugitifs. Départ à 5 min, révélation toutes les 5 min.
async function agentGame(agents, minutes = 6) {
  const { id } = await readyGame(2, 3, 4);
  await call(1, 'set_player_role', users[3], 'hunter');
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 0, 0);
  for (const [user, agent] of Object.entries(agents)) await call(user, 'set_agent', agent);
  await launch();
  await ago(minutes);
  return id;
}
let powerCount = 0;
const power = (user, ultimate = false, at = here, bearing = null) =>
  call(user, 'use_power', ultimate, `20000000-0000-4000-8000-${String(++powerCount).padStart(12, '0')}`, at.lat, at.lng, bearing);
const report = (user, at = here, trail = null) =>
  call(user, 'report_position', at.lat, at.lng, trail && JSON.stringify(trail));
// Décale tous les pouvoirs dans le passé, positions retenues comprises.
const powersAgo = (seconds) => db.query(`
  update public.powers set used_at = used_at - make_interval(secs => $1), until_at = until_at - make_interval(secs => $1),
    state = (select coalesce(jsonb_object_agg(key, case
      when value ? 'at' then value || jsonb_build_object('at', (value ->> 'at')::float8 - $1::float8)
      when key = 'running_at' then to_jsonb((value #>> '{}')::float8 - $1::float8) else value end), '{}') from jsonb_each(state))`, [seconds]);
const north = (m) => point(here.lat + m / 111320, here.lng);
const told = async (event) => (await events(event)).map((m) => m.payload);
const forget = () => db.exec('delete from realtime.messages');

test('agents : choisis au salon, tirés au sort sinon, figés en partie', async () => {
  await readyGame(2, 3, 4);
  assert.equal((await call(2, 'set_agent', 'dragon')).error, 'invalid_settings');
  assert.equal(player(await call(2, 'set_agent', 'rabbit'), 2).agent, 'rabbit');
  const lobby = await launch();
  assert.equal(player(lobby, 2).agent, 'rabbit');
  assert.ok(lobby.players.every((p) => ['phantom', 'watcher', 'scout', 'rabbit', 'bomber', 'prank'].includes(p.agent)));
  assert.equal((await call(2, 'set_agent', 'scout')).error, 'already_started');
  assert.equal((await power(2)).error, 'unavailable'); // avant le départ
});

test('agents : le hasard ne donne ceux de Planque+ qu’à ses membres', async () => {
  const { id } = await readyGame(2, 3, 4);
  await call(2, 'set_profile', null, true);
  const drawn = { member: new Set(), others: new Set() };
  for (let i = 0; i < 40; i++) {
    await db.query('update public.games set started_at = null where id = $1', [id]);
    await db.query('update public.game_players set agent = null where game_id = $1', [id]);
    await db.query('update public.games set started_at = now() where id = $1', [id]);
    const { rows } = await db.query('select plus, agent from public.game_players where game_id = $1', [id]);
    for (const row of rows) drawn[row.plus ? 'member' : 'others'].add(row.agent);
  }
  assert.deepEqual([...drawn.others].sort(), ['phantom', 'scout', 'watcher']);
  assert.ok(['rabbit', 'bomber', 'prank'].some((agent) => drawn.member.has(agent)));
});

test('agents : recharge, ultime unique, remis à neuf au salon', async () => {
  await agentGame({ 1: 'watcher', 2: 'phantom' });
  const first = await power(2);
  assert.equal(first.error, undefined);
  assert.ok(first.power.ability_until < first.power.ready_at);
  assert.equal((await power(2)).error, 'not_ready');
  await powersAgo(301);
  assert.equal((await power(2)).error, undefined);
  assert.equal((await power(2, true)).power.ultimate_used, true);
  await powersAgo(301);
  assert.equal((await power(2, true)).error, 'not_ready');
  assert.equal((await power(1, false, point(95, 0))).error, 'unavailable');
  await call(1, 'stop_game');
  assert.equal((await db.query('select * from public.powers')).rows.length, 0);
});

test('Fantom fugitif : cercle doublé, puis révélation annulée pour toute l’équipe', async () => {
  await agentGame({ 2: 'phantom' }, 9.8);
  await power(2);
  await powersAgo(20);
  await ago(10.1);
  const seen = (lobby, user) => lobby.signatures.find((s) => s.player_id === users[user]);
  assert.equal(seen(await call(2, 'send_signature', 1, here.lat, here.lng), 2).radius, 300);
  assert.equal(seen(await call(4, 'send_signature', 1, here.lat, here.lng), 4).radius, 150);
  await power(2, true);
  await ago(15.1);
  for (const user of [2, 4]) {
    const lobby = await call(user, 'send_signature', 2, here.lat, here.lng);
    assert.deepEqual(lobby.signatures.map((s) => s.index), [1, 1]);
  }
  await ago(20.1);
  assert.equal(seen(await call(4, 'send_signature', 3, here.lat, here.lng), 4).index, 3);
});

test('Fantom chasseur : direction du plus proche, puis un cercle par fugitif', async () => {
  const id = await agentGame({ 1: 'phantom' });
  assert.equal((await items(2)).track, null);
  await power(1);
  assert.equal((await items(2)).track.every, 4000);
  assert.equal((await items(3)).track, null);
  await forget();
  await report(2, north(300));
  await report(4, north(-100));
  await report(2, north(290));
  assert.deepEqual((await told('heading')).map((h) => h.bearing), [0, 180]);
  await powersAgo(20);
  await power(1, true);
  await forget();
  for (const user of [2, 2, 4]) await report(user, north(400));
  const seen = await events('contact');
  assert.equal(seen.length, 2);
  assert.equal(seen[0].topic, await topic(id, 'hunter'));
  assert.equal(seen[0].payload.radius, 100);
  assert.ok(meters(seen[0].payload.center, north(400)) <= 86);
  assert.equal((await report(2)).track, null);
});

test('Eliott : l’alarme sonne pour son camp, sans se trahir', async () => {
  const id = await agentGame({ 1: 'watcher', 2: 'watcher', 3: 'scout' });
  await power(2);
  assert.equal((await items(4)).sensors.length, 1);
  const hunter = await items(1);
  assert.deepEqual([hunter.sensors, hunter.track.every], [[], 15000]);
  await forget();
  assert.deepEqual(await report(1, north(250)), { track: hunter.track, spotted: false, ran: null });
  assert.equal((await told('alarm')).length, 0);
  assert.equal((await report(1, north(150))).spotted, false);
  const [alarm] = await events('alarm');
  assert.equal(alarm.topic, await topic(id, 'fugitive'));
  assert.deepEqual(Object.keys(alarm.payload), ['sensor']);
  // Un drone qui passe dessus la dévoile, pas un drone lancé de l'autre côté.
  await power(3, false, north(-600), 180);
  assert.deepEqual((await items(1)).sensors, []);
  await db.exec("delete from public.powers where effect = 'band'");
  await power(3, false, north(-600), 0);
  assert.equal((await items(1)).sensors[0].ours, false);
});

test('Eliott : caméras piratées et confinement', async () => {
  await agentGame({ 1: 'watcher', 2: 'watcher' });
  await power(2, true);
  await forget();
  assert.equal((await report(3)).spotted, true);
  assert.equal((await told('contact'))[0].player_id, users[3]);
  await powersAgo(60);

  await power(1, true);
  assert.equal((await items(2)).sensors[0].kind, 'confine');
  assert.equal((await report(2)).spotted, false);
  await powersAgo(21);
  assert.equal((await report(4, north(180))).track, null); // sorti à temps
  const seen = [];
  for (const m of [100, 400, 500]) seen.push(await report(2, north(m)));
  assert.deepEqual(seen.map((r) => r.spotted), [true, true, true]);
  assert.equal(seen[2].track, null);
});

test('Éclaireur : bande de 100 m, déconnexion et pistage', async () => {
  await agentGame({ 1: 'scout', 2: 'scout' });
  assert.equal((await power(1)).error, 'unavailable'); // sans direction
  await power(1, false, here, 90);
  const east = (m, n = 0) => point(here.lat + n / 111320, here.lng + m / (111320 * Math.cos((here.lat * Math.PI) / 180)));
  assert.equal((await report(2, east(700, 45))).spotted, true);
  assert.equal((await report(2, east(700, 90))).spotted, true); // repéré jusqu'au bout
  assert.deepEqual(await report(4, east(-100)), { track: null, spotted: false, ran: null });
  await powersAgo(20);

  await power(1, true);
  assert.equal((await items(4)).track.trail, true);
  await forget();
  await report(4, here, [1, 2, 3].map((minutes) => ({ ...north(minutes * 100), minutes })));
  const trail = await told('contact');
  assert.deepEqual(trail.map((c) => c.minutes_ago), [1, 2, 3]);
  assert.ok(meters(trail[2].center, north(300)) <= 35);
  await power(2, true);
  assert.equal((await items(2)).track, null);
  await ago(10.1);
  assert.deepEqual((await call(2, 'send_signature', 1, here.lat, here.lng)).signatures, []);
  assert.ok(await touch(1, 2, 900)); // toujours capturable
});

test('Lapin fugitif : courir efface les cercles, puis le Grand Show', async () => {
  await agentGame({ 2: 'rabbit' }, 10.1);
  await call(4, 'send_signature', 1, here.lat, here.lng);
  await power(2);
  await report(2);
  await powersAgo(5);
  assert.equal((await report(2, north(6))).spotted, false); // il marche
  assert.equal((await call(1, 'get_lobby')).signatures.length, 1);
  await powersAgo(5);
  assert.equal((await report(2, north(21))).spotted, true);
  assert.deepEqual((await call(1, 'get_lobby')).signatures, []);
  assert.deepEqual((await call(2, 'send_signature', 1, here.lat, here.lng)).signatures, []);
  await powersAgo(60);
  await ago(15.1);
  assert.equal((await call(4, 'send_signature', 2, here.lat, here.lng)).signatures.length, 1);

  await power(2, true);
  let at = 0;
  const run = async (times) => {
    let last;
    for (let i = 0; i < times; i++) {
      await powersAgo(5);
      last = await report(2, north((at += 15)));
    }
    return last;
  };
  const ruledOut = async () => (await db.query('select 1 from public.extraction_zones where ruled_out')).rows.length;
  await report(2, north(0));
  assert.equal((await run(5)).ran, 25);
  assert.equal(await ruledOut(), 0);
  await run(1);
  assert.equal(await ruledOut(), 1);
  await run(6);
  await ago(20.1);
  assert.equal((await call(4, 'send_signature', 3, here.lat, here.lng)).signatures[0].radius, 225);
  await run(12);
  assert.ok((await items(1)).track);
  assert.equal((await report(1)).spotted, true);
});

test('Lapin chasseur : 150 m de course donnent un scan, la battue repère à l’arrêt', async () => {
  await agentGame({ 1: 'rabbit' });
  await power(1);
  for (let i = 0; i <= 10; i++) {
    await powersAgo(5);
    await report(1, north(i * 15.5));
  }
  assert.equal((await items(1)).track, null);
  await forget();
  await report(2);
  assert.equal((await told('contact'))[0].radius, 150);
  await powersAgo(60);
  await power(1, true);
  await report(2);
  await powersAgo(5);
  assert.equal((await report(2, north(20))).spotted, false);
  await powersAgo(5);
  assert.equal((await report(2, north(22))).spotted, true);
});

test('agents : un capturé perd ses pouvoirs et ne renseigne plus personne', async () => {
  await agentGame({ 1: 'watcher', 2: 'watcher' });
  await power(2);
  await power(1);
  await call(1, 'capture', await touch(1, 2, 950));
  assert.deepEqual(Object.keys(await items(2)).sort(), ['items', 'missions', 'voice']);
  assert.equal((await power(2, true)).error, 'unavailable');
  assert.equal((await report(2)).track, null);
  assert.equal((await items(1)).track, null);
  await assert.rejects(as(1, 'select * from public.powers'), /permission denied/);
  await assert.rejects(as(1, 'select private.is_offline(auth.uid())'), /permission denied/);
});

test('étapes : objets, missions puis zones apparaissent en cours de partie', async () => {
  await itemGame();
  const seen = async (user, minutes) => {
    await ago(minutes);
    const { items: objects, missions: tasks, zones } = await items(user);
    return [objects.length > 0, tasks.length > 0, zones.length];
  };
  const [radar] = await stored('radar');
  assert.deepEqual(await seen(2, 4.9), [false, false, 0]);
  assert.equal((await pick(2, radar)).error, 'unavailable');
  assert.deepEqual(await seen(2, 5.1), [true, false, 0]);
  const [quiet] = await missions('quiet');
  assert.equal((await finish(2, quiet)).error, 'unavailable');
  assert.deepEqual(await seen(2, 12.6), [true, true, 0]);
  assert.deepEqual(await seen(2, 20.1), [true, true, 3]);
  assert.deepEqual(await seen(1, 20.1), [true, true, 0]); // deux minutes plus tard
  assert.deepEqual(await seen(1, 22.1), [true, true, 3]);

  // Aux trois quarts, seule la vraie reste, et une fausse ne compte plus.
  const [real, fake] = await zoneRows();
  for (const user of [1, 2]) assert.deepEqual(await seen(user, 38.8), [true, true, 1]);
  assert.equal((await items(2)).zones[0].id, real.id);
  assert.equal((await hold(2, fake)).error, 'unavailable');
  assert.equal((await hold(2, real)).error, undefined);
});

test('pause : tout joueur arrête la partie, et rien ne se perd à la reprise', async () => {
  const id = await itemGame(13);
  const before = await call(2, 'get_lobby');
  assert.equal(before.launched_at, before.started_at);
  const paused = await call(2, 'pause_game');
  assert.equal(paused.paused_by, users[2]);
  assert.equal((await call(1, 'pause_game')).paused_at, paused.paused_at);

  const [radar] = await stored('radar');
  assert.equal((await pick(2, radar)).error, 'unavailable');
  assert.deepEqual(await call(2, 'send_signature', 1, here.lat, here.lng), { error: 'invalid_signature' });
  assert.deepEqual(await call(2, 'voice_access'), { error: 'not_in_game' });
  assert.deepEqual(await call(4, 'resume_game'), { error: 'not_host' });

  await db.query("update public.games set paused_at = paused_at - interval '10 minutes' where id = $1", [id]);
  await db.query("update public.games set started_at = started_at - interval '10 minutes' where id = $1", [id]);
  const resumed = await call(1, 'resume_game');
  assert.equal(resumed.paused_at, null);
  assert.ok(Math.abs(resumed.started_at - before.started_at) < 5000);
  assert.ok(Math.abs(resumed.launched_at - (before.launched_at - 600000)) < 5);
  assert.equal((await pick(2, radar)).picked, 'radar');

  await call(1, 'pause_game');
  await call(1, 'stop_game');
  assert.equal((await call(1, 'get_lobby')).paused_at, null);
  assert.deepEqual(await call(5, 'pause_game'), { error: 'not_in_game' });
  await assert.rejects(call('anon', 'pause_game'), /permission denied/);
});

test('pause : les recharges et les contacts sont décalés', async () => {
  const id = await agentGame({ 2: 'phantom' }, 11);
  await power(2, false);
  const until = async () => (await db.query('select until_at, used_at from public.powers where game_id = $1', [id])).rows[0];
  const before = await until();
  await call(1, 'pause_game');
  await db.query("update public.games set paused_at = paused_at - interval '3 minutes' where id = $1", [id]);
  await call(1, 'resume_game');
  const after = await until();
  for (const key of ['until_at', 'used_at']) assert.ok(Math.abs(after[key] - before[key] - 180000) < 5000, key);
});

test('profil : avatar et badge, jamais autre chose', async () => {
  await readyGame(2);
  const lobby = await call(2, 'set_profile', 'fox', true);
  assert.deepEqual([player(lobby, 2).avatar, player(lobby, 2).plus], ['fox', true]);
  assert.deepEqual([player(lobby, 1).avatar, player(lobby, 1).plus], [null, false]);
  assert.deepEqual(await call(2, 'set_profile', '<b>', true), { error: 'invalid_settings' });
  assert.deepEqual(await call(5, 'set_profile', 'fox', true), { error: 'not_in_game' });
});

test('vocal : le salon change quand un camp change, et un capturé n’en a plus', async () => {
  await itemGame(13);
  const room = async (user) => (await call(user, 'voice_access')).room;
  await pick(4, (await stored('talkie'))[0]);
  const before = await room(4);
  assert.ok(before);
  await db.query('update public.game_players set captured_at = now() where user_id = $1', [users[2]]);
  assert.notEqual(await room(4), before);
  assert.deepEqual(await call(2, 'voice_access'), { error: 'not_in_game' });
});

// Pièges, illusions, coffre-fort -------------------------------------------------------------------

const east = (n, e) => point(here.lat + n / 111320, here.lng + e / (111320 * Math.cos((here.lat * Math.PI) / 180)));
// Recule aussi les positions retenues par les pièges.
const trapsAgo = async (seconds) => {
  await powersAgo(seconds);
  await db.query(`update public.powers set state = jsonb_set(state, '{last}', (
    select jsonb_object_agg(key, value || jsonb_build_object('at', (value ->> 'at')::float8 - $1::float8))
    from jsonb_each(state -> 'last'))) where state ? 'last'`, [seconds]);
};
/** Le joueur court 100 m vers le nord et laisse un fil derrière lui. */
async function layWire(user) {
  assert.equal((await power(user)).error, undefined);
  let last;
  for (let i = 0; i <= 5; i++) {
    last = await report(user, north(i * 20));
    await trapsAgo(5);
  }
  return last;
}

test('artificier : 20 s de course tendent un fil, que seul son camp voit', async () => {
  await agentGame({ 2: 'bomber' });
  const last = await layWire(2);
  assert.ok(last.ran === null || last.ran >= 20);
  const [wire] = (await items(4)).traps;
  assert.equal(wire.kind, 'wire');
  assert.equal(wire.ours, true);
  assert.ok(wire.path.length >= 5);
  assert.deepEqual((await items(1)).traps, []);

  // Passer à côté ne déclenche rien ; le franchir repère le chasseur et laisse une charge.
  await report(1, east(50, -100));
  await trapsAgo(5);
  assert.equal((await report(1, east(50, -60))).spotted, false);
  await trapsAgo(5);
  await forget();
  assert.equal((await report(1, east(50, 20))).spotted, true);
  const [contact] = await told('contact');
  assert.equal(contact.player_id, users[1]);
  assert.deepEqual((await items(2)).traps.map((t) => t.kind), ['charge']);
  assert.equal((await report(1, east(50, 40))).spotted, true); // encore repéré quelques secondes
  await trapsAgo(11);
  assert.equal((await report(1, east(50, 60))).spotted, false);
});

test('artificier : marcher ne tend pas de fil', async () => {
  await agentGame({ 2: 'bomber' });
  await power(2);
  for (let i = 0; i <= 6; i++) {
    await report(2, north(i * 6));
    await trapsAgo(5);
  }
  assert.deepEqual((await items(2)).traps, []);
});

test('réaction en chaîne : un chasseur soufflé doit s’éloigner avant de chercher un contact', async () => {
  await agentGame({ 2: 'bomber' });
  assert.equal((await power(2, true)).error, 'no_trap');
  await layWire(2);
  assert.equal((await power(2, true)).error, undefined);
  assert.deepEqual((await items(2)).traps, []);
  const [blast] = (await items(1)).sensors;
  assert.equal(blast.kind, 'blast');
  assert.ok(blast.closes_at < blast.until);
  await report(1, north(50));
  assert.equal((await touch(1, 2, 901)).error, undefined);
  await trapsAgo(16);
  await report(1, north(50));
  await report(3, north(500));
  await noPause();
  assert.equal((await call(1, 'start_contact', probe(902), here.lat, here.lng)).error, 'retreat');
  const before = (await items(1)).contacts;
  await be(2, here);
  await be(1, here);
  assert.deepEqual((await items(1)).contacts, before);
  assert.equal((await call(3, 'start_contact', probe(903), here.lat, here.lng)).error, undefined);
  assert.deepEqual((await items(1)).sensors.map((s) => s.kind).filter((k) => k === 'retreat'), ['retreat']);
  assert.ok(!(await items(3)).sensors.some((s) => s.kind === 'retreat'));
  await report(1, north(300));
  assert.equal((await call(1, 'start_contact', probe(904), here.lat, here.lng)).error, undefined);
});

test('cordon : visible des fugitifs, et son explosion les repère', async () => {
  await agentGame({ 1: 'bomber' });
  await layWire(1);
  assert.deepEqual((await items(2)).traps.map((t) => [t.kind, t.ours]), [['wire', false]]);
  await power(1, true);
  await trapsAgo(16);
  assert.equal((await report(2, north(60))).spotted, true);
  assert.equal((await report(4, north(400))).spotted, false);
});

test('leurre : un faux joueur identique à un vrai, jusqu’à ce qu’on l’approche', async () => {
  await agentGame({ 2: 'prank' });
  await forget();
  await power(2);
  const [fake] = await told('contact');
  assert.equal(fake.player_id, users[2]);
  assert.equal(fake.radius, 40);
  assert.ok(meters(fake.center, here) < 90);
  await report(2, here);
  assert.equal((await told('contact')).length, 2);
  await report(1, north(400));
  assert.deepEqual(await told('decoy'), []);
  await report(1, fake.center);
  await report(1, (await db.query("select lat, lng from public.powers where effect = 'decoy'")).rows[0]);
  assert.deepEqual((await told('decoy'))[0], { player_id: users[2] });
  assert.equal((await items(1)).track, null);
});

test('piratage : seulement les écrans d’en face', async () => {
  await agentGame({ 1: 'prank' });
  await power(1, true);
  assert.ok((await items(2)).hacked_until);
  assert.equal((await items(3)).hacked_until, null);
  await powersAgo(46);
  assert.equal((await items(2)).hacked_until, null);
});

test('caméra urbaine : dit qu’un fugitif est là, jamais où ni qui', async () => {
  const id = await itemGame();
  const [camera] = await stored('camera');
  assert.equal((await pick(2, camera)).error, 'unavailable');
  await pick(1, camera);
  await forget();
  const spot = north(300);
  assert.equal((await call(1, 'use_item', camera.id, probe(950), spot.lat, spot.lng)).error, undefined);
  await call(2, 'answer_probe', probe(950), here.lat, here.lng);
  assert.deepEqual(await events('watched'), []);
  await call(4, 'answer_probe', probe(950), north(250).lat, north(250).lng);
  assert.deepEqual(await events('watched'), [{ topic: await topic(id, 'hunter'), payload: { probe: probe(950) } }]);
  assert.deepEqual(await events('contact'), []);
});

test('avis de recherche : un seul fugitif repéré, 30 s', async () => {
  await itemGame();
  const [wanted] = await stored('wanted');
  await pick(1, wanted);
  assert.equal((await call(1, 'use_item', wanted.id, probe(960), null, null)).error, undefined);
  const spotted = [(await report(2)).spotted, (await report(4)).spotted];
  assert.deepEqual(spotted.sort(), [false, true]);
  assert.equal((await call(1, 'use_item', wanted.id, probe(961), null, null)).error, 'unavailable');
  await powersAgo(31);
  assert.equal((await report(2)).spotted || (await report(4)).spotted, false);
});

test('coffre-fort : au premier camp, la vraie sortie ou tous les fugitifs', async () => {
  await itemGame(13);
  const [vault] = await missions('vault');
  assert.equal(vault.challenge, 'safe');
  assert.equal((await call(2, 'finish_mission', vault.id, vault.lat + 0.001, vault.lng)).error, 'unavailable');
  assert.equal((await finish(2, vault)).reward, 'exit');
  const { rows } = await db.query('select is_real from public.extraction_zones where not ruled_out');
  assert.deepEqual(rows, [{ is_real: true }]);
  assert.equal((await finish(1, vault)).error, 'unavailable');
  assert.ok(!(await missionIds(4)).includes(vault.id));

  await db.exec('delete from public.mission_wins');
  assert.equal((await finish(1, vault)).reward, 'spot');
  assert.equal((await report(2)).spotted, true);
});

// Rôle caché ---------------------------------------------------------------------------------------

/** Quatre joueurs, un seul chasseur tiré au sort. Rend les numéros de chacun. */
async function hiddenGame(minutes = 6, itemCount = 0, missionCount = 0) {
  const { id } = await readyGame(2, 3, 4);
  await call(1, 'update_game_settings', 'hidden', 45, 5, 5, itemCount, missionCount);
  const lobby = await call(1, 'start_game', JSON.stringify(places(itemCount + missionCount + 3)));
  assert.ok(lobby.started_at, JSON.stringify(lobby));
  await ago(minutes);
  const { rows } = await db.query('select user_id, role from public.game_players');
  const of = (role) => rows.filter((r) => r.role === role).map((r) => Number(Object.keys(users).find((k) => users[k] === r.user_id)));
  return { id, hunter: of('hunter')[0], fugitives: of('fugitive') };
}

test('rôle caché : aucun rôle n’est envoyé aux autres avant la fin', async () => {
  const { id } = await readyGame(2);
  await call(1, 'update_game_settings', 'hidden', 45, 5, 5, 0, 0);
  assert.deepEqual(await launch(), { error: 'too_few_players' });
  await call(1, 'stop_game');
  await call(1, 'leave_game');
  await call(2, 'leave_game');

  const game = await hiddenGame();
  assert.equal(game.fugitives.length, 3);
  const all = await db.query('select payload::text from realtime.messages where payload::text like \'%"players"%\'');
  const running = all.rows.map((r) => JSON.parse(r.payload)).filter((m) => m.started_at);
  assert.ok(running.length > 0);
  assert.ok(running.every((m) => m.players.every((p) => p.role === null) && !('own_role' in m)));
  const own = await call(game.hunter, 'get_lobby');
  assert.equal(own.own_role, 'hunter');
  assert.ok(own.players.every((p) => p.role === null));
  assert.equal((await call(game.fugitives[0], 'get_lobby')).own_role, 'fugitive');
  assert.deepEqual(await call(game.hunter, 'voice_access'), { error: 'no_talkie' });
  await ago(51);
  assert.ok((await call(1, 'get_lobby')).players.every((p) => p.role));
});

test('rôle caché : les révélations montrent tout le monde', async () => {
  const { hunter } = await hiddenGame(10.2);
  const lobby = await call(hunter, 'send_signature', 1, here.lat, here.lng);
  assert.deepEqual(lobby.signatures.map((s) => s.player_id), [users[hunter]]);
  assert.ok(!('role' in lobby.signatures[0]));
});

test('rôle caché : la radio distingue allié et adversaire, et permet la capture', async () => {
  const { hunter, fugitives } = await hiddenGame();
  const [first, second, third] = fugitives;
  assert.equal((await call(first, 'start_contact', probe(701), here.lat, here.lng)).error, undefined);
  assert.equal((await call(first, 'start_contact', probe(702), here.lat, here.lng)).error, 'unavailable');
  await forget();
  for (const user of [first, second, hunter]) await call(user, 'answer_probe', probe(701), here.lat, here.lng);
  await call(third, 'answer_probe', probe(701), north(200).lat, north(200).lng);
  assert.deepEqual((await told('radio')).map((m) => [m.player_id, m.ally]), [[users[second], true], [users[hunter], false]]);
  assert.deepEqual((await items(hunter)).contacts, []); // un fugitif qui écoute ne se livre pas

  await call(hunter, 'start_contact', probe(703), here.lat, here.lng);
  await call(second, 'answer_probe', probe(703), here.lat, here.lng);
  const [{ code }] = (await items(second)).contacts;
  assert.ok(!JSON.stringify(await told('touch')).includes(users[second]));
  assert.equal((await call(hunter, 'capture', code)).captured, users[second]);
  const lobby = await call(first, 'get_lobby');
  assert.equal(player(lobby, second).role, 'fugitive');
  assert.equal(player(lobby, hunter).role, null);
  assert.equal(player(lobby, hunter).catches, 0);
});

test('rôle caché : fusée éclairante pour tous, ralliement pour ses alliés', async () => {
  const { hunter, fugitives } = await hiddenGame(6, 12);
  const [flare] = await stored('flare');
  const [rally] = await stored('rally');
  assert.deepEqual(await stored('talkie'), []);
  const [first, second] = fugitives;
  await pick(first, flare);
  await pick(first, rally);
  await forget();
  await call(first, 'use_item', flare.id, probe(710), here.lat, here.lng);
  await call(hunter, 'answer_probe', probe(710), north(100).lat, north(100).lng);
  await call(second, 'answer_probe', probe(710), north(300).lat, north(300).lng);
  const seen = await told('flare');
  assert.deepEqual(seen.map((m) => [m.player_id, m.role]), [[users[hunter], 'hunter'], [users[hunter], 'hunter']]);
  await call(first, 'use_item', rally.id, probe(711), here.lat, here.lng);
  assert.deepEqual((await items(second)).sensors.map((s) => s.kind), ['rally']);
  assert.deepEqual((await items(hunter)).sensors, []);
  assert.equal((await items(hunter)).track, null);
});

test('rôle caché : un pouvoir ne nomme personne', async () => {
  const { hunter, fugitives } = await hiddenGame();
  await db.query("update public.game_players set agent = 'phantom' where user_id = $1", [users[hunter]]);
  await power(hunter, true);
  await forget();
  await report(fugitives[0]);
  const [contact] = await told('contact');
  assert.ok(contact.center && !('player_id' in contact));
});

test('checkpoint : pour les chasseurs seulement', async () => {
  await readyGame(2, 3, 4);
  await call(1, 'set_player_role', users[3], 'hunter');
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 0, 8);
  await call(1, 'start_game', JSON.stringify(places(11)));
  await ago(13);
  const [patrol] = await missions('patrol');
  assert.equal(patrol.challenge, 'checkpoint');
  assert.ok(!(await missionIds(2)).includes(patrol.id));
  assert.equal((await finish(2, patrol)).error, 'unavailable');
  assert.equal((await finish(1, patrol)).reward, 'scan');
  assert.deepEqual(await told('mission'), []);
});

test('alibi : se contredire repère le fugitif 10 s', async () => {
  await itemGame(13);
  const [quiet] = await missions('quiet');
  await db.query("update public.missions set challenge = 'alibi' where id = $1", [quiet.id]);
  assert.equal((await report(2)).spotted, false);
  await call(2, 'fail_mission', quiet.id);
  assert.equal((await report(2)).spotted, true);
  assert.equal((await report(4)).spotted, false);
  const [relay] = await missions('relay');
  await powersAgo(11);
  await call(2, 'fail_mission', relay.id);
  assert.equal((await report(2)).spotted, false);
});

// Pacte et mission spéciale -------------------------------------------------------------------------

/** Pacte proposé maintenant au joueur 2, avec cette offre. */
async function offer(gain, cost, minutes = 21) {
  const id = await agentGame({ 2: 'phantom', 4: 'phantom', 1: 'phantom' }, minutes);
  await db.query('update public.pacts set user_id = $1, due_at = now(), gain = $2, cost = $3', [users[2], gain, cost]);
  return id;
}

test('pacte : proposé une fois, à un fugitif, à l’heure dite', async () => {
  await agentGame({}, 6);
  const { rows: [pact] } = await db.query('select * from public.pacts');
  const target = [2, 4].find((u) => users[u] === pact.user_id);
  assert.ok(target);
  assert.ok((await items(target)).pact_at);
  assert.equal((await items(target === 2 ? 4 : 2)).pact_at, null);
  assert.equal((await items(1)).pact_at, null);
  assert.equal((await call(target, 'open_pact')).error, 'unavailable');
  await db.exec('update public.pacts set due_at = now()');
  const first = await call(target, 'open_pact');
  assert.ok(first.gain && first.cost && first.until);
  assert.deepEqual(await call(target, 'open_pact'), first);
  assert.equal((await call(1, 'open_pact')).error, 'unavailable');
  assert.equal((await call(target, 'answer_pact', false)).error, undefined);
  assert.equal((await items(target)).pact_at, null);
  assert.equal((await call(target, 'answer_pact', true)).error, 'unavailable');
  await assert.rejects(as(1, 'select * from public.pacts'), /permission denied/);
});

test('pacte : passe à un autre si le joueur choisi est pris ou s’en va, et suit les pauses', async () => {
  const id = await agentGame({}, 6);
  const { rows: [pact] } = await db.query('select * from public.pacts');
  await call(1, 'pause_game');
  await db.query("update public.games set paused_at = paused_at - interval '5 minutes' where id = $1", [id]);
  await call(1, 'resume_game');
  const { rows: [later] } = await db.query('select * from public.pacts');
  assert.ok(Math.abs(later.due_at - pact.due_at - 300000) < 5000);
  await db.query('update public.game_players set captured_at = now() where user_id = $1', [pact.user_id]);
  const { rows: [moved] } = await db.query('select * from public.pacts');
  assert.ok(moved.user_id && moved.user_id !== pact.user_id);
});

test('pacte : chaque avantage et chaque contrepartie s’appliquent', async () => {
  for (const gain of ['immune', 'ghost', 'recharge', 'truce', 'spot', 'exit', 'talkie', 'wide']) {
    await offer(gain, 'slow');
    assert.equal((await call(2, 'answer_pact', true)).error, undefined, gain);
    if (gain === 'immune') {
      await touch(1, 2, 801);
      assert.deepEqual((await items(1)).contacts, []);
    } else if (gain === 'spot') assert.equal((await report(1)).spotted, true);
    else if (gain === 'truce') {
      await power(1, true);
      assert.equal((await items(4)).track, null);
    } else if (gain === 'exit') assert.equal((await items(4)).zones.filter((z) => z.ruled_out).length, 2);
    for (const user of [1, 2, 3, 4]) await call(user, 'leave_game');
  }
  for (const cost of ['tracer', 'cap', 'snitch', 'slow', 'mute', 'traitor', 'bribe', 'precise']) {
    await offer('recharge', cost);
    assert.equal((await call(2, 'answer_pact', true)).error, undefined, cost);
    if (cost === 'tracer') {
      assert.equal((await report(2)).spotted, true);
      await powersAgo(30);
      assert.equal((await report(2)).spotted, false);
      await powersAgo(91);
      assert.equal((await report(2)).spotted, true);
    } else if (cost === 'snitch') {
      assert.equal((await report(2)).spotted, false);
      await power(2);
      assert.equal((await report(2)).spotted, true);
    } else if (cost === 'slow') {
      await touch(1, 2, 802);
      const [{ expires_at }] = (await items(1)).contacts;
      assert.ok(expires_at - Date.now() > 80000);
    } else if (cost === 'mute') {
      assert.deepEqual(await call(2, 'voice_access'), { error: 'no_talkie' });
      assert.ok((await call(4, 'voice_access')).room);
      assert.equal((await items(2)).voice, false);
    } else if (cost === 'traitor') assert.equal((await report(4)).spotted, true);
    else if (cost === 'bribe') {
      const { rows } = await db.query("select used_reveal from public.items where kind = 'beacon' order by 1");
      assert.equal(rows.length, 2);
    }
    for (const user of [1, 2, 3, 4]) await call(user, 'leave_game');
  }
});

test('mission spéciale : la réponse se lit sur place, et l’hôte ne peut pas la donner', async () => {
  await readyGame(2, 3, 4);
  await call(1, 'set_player_role', users[3], 'hunter');
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 0, 0);
  assert.deepEqual(await call(2, 'set_special_mission', here.lat, here.lng, 'Question ?', 'x'), { error: 'not_host' });
  assert.deepEqual(await call(1, 'set_special_mission', here.lat, here.lng, 'Question ?', ' ! '), { error: 'invalid_settings' });
  const lobby = await call(1, 'set_special_mission', here.lat, here.lng, 'Année gravée sur la fontaine ?', 'Été 1897');
  assert.equal(lobby.special, true);
  assert.ok(!JSON.stringify(lobby).includes('1897'));
  await launch();
  await ago(6);
  assert.equal((await items(2)).question, null);
  await ago(13);
  const view = await items(2);
  assert.equal(view.question, 'Année gravée sur la fontaine ?');
  const [mission] = view.missions;
  assert.equal(mission.kind, 'special');
  assert.equal((await finish(2, mission.id ? { id: mission.id, ...here } : null)).error, 'unavailable');
  const answer = (user, text, at = here) => call(user, 'answer_special_mission', mission.id, text, at.lat, at.lng);
  assert.equal((await answer(1, 'été 1897')).error, 'unavailable');
  assert.deepEqual((await items(1)).missions, []);
  assert.equal((await answer(2, '1898')).error, 'wrong_answer');
  assert.equal((await answer(2, 'ete1897', north(500))).error, 'unavailable');
  assert.equal((await answer(2, ' ÉTÉ 1897')).reward, 'exit');
  assert.equal((await answer(3, 'été 1897')).error, 'unavailable');
  await assert.rejects(as(1, 'select * from public.special_missions'), /permission denied/);

  // Toujours prête pour la manche suivante, puis retirée.
  await call(1, 'stop_game');
  assert.equal((await call(1, 'get_lobby')).special, true);
  assert.equal((await call(1, 'set_special_mission', null, null, null, null)).special, false);
  const far = north(5000);
  assert.deepEqual(await call(1, 'set_special_mission', far.lat, far.lng, 'Question ?', '42'), { error: 'invalid_settings' });
  await call(1, 'set_special_mission', here.lat, here.lng, 'Question ?', '42');
  const moved = { type: 'circle', center: north(5000), radius: 500 };
  assert.equal((await call(1, 'update_zone', JSON.stringify(moved))).special, false);
});

test('mission spéciale : cinq essais par joueur', async () => {
  await readyGame(2);
  await call(1, 'update_game_settings', 'classic', 45, 5, 5, 0, 0);
  await call(1, 'set_special_mission', here.lat, here.lng, 'Question ?', '42');
  await launch();
  await ago(13);
  const [mission] = (await items(2)).missions;
  for (let i = 0; i < 5; i++) await call(2, 'answer_special_mission', mission.id, String(i), here.lat, here.lng);
  assert.equal((await call(2, 'answer_special_mission', mission.id, '42', here.lat, here.lng)).error, 'unavailable');
});

test('départ anticipé : l’hôte lâche les chasseurs, et tout suit', async () => {
  const id = await itemGame(1);
  const before = await call(1, 'get_lobby');
  const due = async () => (await db.query('select due_at from public.pacts where game_id = $1', [id])).rows[0].due_at;
  const pact = await due();
  assert.deepEqual(await call(2, 'skip_head_start'), { error: 'not_host' });
  assert.equal((await call(1, 'get_lobby')).started_at, before.started_at);
  await call(1, 'pause_game');
  assert.equal((await call(1, 'skip_head_start')).started_at, before.started_at);
  await call(1, 'resume_game');

  const after = await call(1, 'skip_head_start');
  assert.ok(Math.abs(after.started_at - (after.server_time - 300000)) < 1000);
  assert.ok(Math.abs(after.launched_at - before.launched_at) < 5);
  assert.ok(Math.abs(pact - (await due()) - 240000) < 5000);
  // Une fois la chasse ouverte, le bouton ne fait plus rien.
  assert.equal((await call(1, 'skip_head_start')).started_at, after.started_at);

  await call(1, 'stop_game');
  assert.equal((await call(1, 'skip_head_start')).started_at, null);
  assert.deepEqual(await call(5, 'skip_head_start'), { error: 'not_in_game' });
  await assert.rejects(call('anon', 'skip_head_start'), /permission denied/);
});

test('vocal : tout le monde ensemble jusqu’au départ des chasseurs', async () => {
  const id = await itemGame(1);
  const room = async (user) => (await call(user, 'voice_access')).room;
  for (const user of [1, 2, 3, 4]) assert.equal(await room(user), `lobby:${id}`);
  await call(1, 'skip_head_start');
  assert.deepEqual(await call(2, 'voice_access'), { error: 'no_talkie' });
  await call(1, 'stop_game');
  for (const user of [1, 2, 3, 4]) await call(user, 'leave_game');

  const game = await hiddenGame(1);
  for (const user of [1, 2, 3, 4]) assert.equal(await room(user), `lobby:${game.id}`);
  await ago(6);
  for (const user of [1, 2, 3, 4]) assert.deepEqual(await call(user, 'voice_access'), { error: 'no_talkie' });
});
