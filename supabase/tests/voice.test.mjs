// Exécute la fonction Edge « voice » hors de Supabase, avec une base simulée.
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { before, beforeEach, test } from 'node:test';

const SECRET = 'secret-de-test';
let handler;
let env;
let database;
let received;

before(async () => {
  globalThis.Deno = { env: { get: (name) => env[name] }, serve: (value) => { handler = value; } };
  globalThis.fetch = async (url, options) => {
    received = { url, ...options };
    return database;
  };
  await import('../functions/voice/index.ts');
});

beforeEach(() => {
  env = {
    SUPABASE_URL: 'https://base.test',
    LIVEKIT_URL: 'wss://vocal.test',
    LIVEKIT_API_KEY: 'cle',
    LIVEKIT_API_SECRET: SECRET,
  };
  received = null;
  database = Response.json({ room: 'lobby:g1', identity: 'u1' });
});

const ask = () => handler(new Request('https://base.test/functions/v1/voice', {
  method: 'POST',
  headers: { authorization: 'Bearer joueur', apikey: 'publique' },
}));

test('signe un jeton limité au salon et au micro', async () => {
  const response = await ask();
  assert.equal(response.status, 200);
  const { url, token } = await response.json();
  assert.equal(url, 'wss://vocal.test');

  const [header, claims, signature] = token.split('.');
  assert.equal(signature, createHmac('sha256', SECRET).update(`${header}.${claims}`).digest('base64url'));
  const content = JSON.parse(Buffer.from(claims, 'base64url'));
  assert.equal(content.iss, 'cle');
  assert.equal(content.sub, 'u1');
  assert.ok(content.exp - Date.now() / 1000 <= 600);
  assert.deepEqual(content.video, {
    room: 'lobby:g1', roomJoin: true, canSubscribe: true, canPublish: true,
    canPublishSources: ['microphone'], canPublishData: false,
  });
});

test('interroge la base au nom du joueur', async () => {
  await ask();
  assert.equal(received.url, 'https://base.test/rest/v1/rpc/voice_access');
  assert.equal(received.headers.authorization, 'Bearer joueur');
  assert.equal(received.headers.apikey, 'publique');
});

test('refuse un joueur sans partie ou sans session', async () => {
  database = Response.json({ error: 'not_in_game' });
  assert.equal((await ask()).status, 403);
  database = Response.json({ message: 'JWT expired' }, { status: 401 });
  const response = await ask();
  assert.equal(response.status, 401);
  assert.deepEqual(await response.json(), { error: 'unauthenticated' });
});

test('dit que le vocal n’est pas configuré, sans interroger la base', async () => {
  delete env.LIVEKIT_API_SECRET;
  assert.equal((await ask()).status, 503);
  assert.equal(received, null);
});
