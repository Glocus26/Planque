// Donne au joueur un jeton LiveKit pour le seul salon vocal auquel il a droit.
//
// Secrets à définir dans Supabase : LIVEKIT_URL, LIVEKIT_API_KEY, LIVEKIT_API_SECRET.
// Aucune clé secrète de Supabase n'est utilisée : la base répond au nom du joueur.

// Le jeton ne sert qu'à entrer ; LiveKit renouvelle ensuite celui des joueurs connectés.
const TOKEN_SECONDS = 600;

Deno.serve(async (request: Request): Promise<Response> => {
  if (request.method !== 'POST') return json({ error: 'method_not_allowed' }, 405);

  const url = Deno.env.get('LIVEKIT_URL');
  const key = Deno.env.get('LIVEKIT_API_KEY');
  const secret = Deno.env.get('LIVEKIT_API_SECRET');
  if (!url || !key || !secret) return json({ error: 'not_configured' }, 503);

  const response = await fetch(`${Deno.env.get('SUPABASE_URL')}/rest/v1/rpc/voice_access`, {
    method: 'POST',
    headers: {
      'content-type': 'application/json',
      authorization: request.headers.get('authorization') ?? '',
      apikey: request.headers.get('apikey') ?? '',
    },
    body: '{}',
  });
  if (!response.ok) {
    // Le détail reste dans les journaux de Supabase.
    console.error('voice_access', response.status, await response.text());
    const refused = response.status === 401 || response.status === 403;
    return refused ? json({ error: 'unauthenticated' }, 401) : json({ error: 'server' }, 502);
  }
  const access = await response.json();
  if (access.error) return json({ error: access.error }, 403);

  const now = Math.floor(Date.now() / 1000);
  const token = await sign({
    iss: key,
    sub: access.identity,
    nbf: now - 30,
    exp: now + TOKEN_SECONDS,
    video: {
      room: access.room,
      roomJoin: true,
      canSubscribe: true,
      canPublish: true,
      canPublishSources: ['microphone'],
      canPublishData: false,
    },
  }, secret);
  return json({ url, token }, 200);
});

async function sign(claims: unknown, secret: string): Promise<string> {
  const encoder = new TextEncoder();
  const part = (value: unknown) => base64Url(encoder.encode(JSON.stringify(value)));
  const content = `${part({ alg: 'HS256', typ: 'JWT' })}.${part(claims)}`;
  const algorithm = { name: 'HMAC', hash: 'SHA-256' };
  const key = await crypto.subtle.importKey('raw', encoder.encode(secret), algorithm, false, ['sign']);
  const signature = await crypto.subtle.sign('HMAC', key, encoder.encode(content));
  return `${content}.${base64Url(new Uint8Array(signature))}`;
}

function base64Url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
}

function json(body: unknown, status: number): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}
