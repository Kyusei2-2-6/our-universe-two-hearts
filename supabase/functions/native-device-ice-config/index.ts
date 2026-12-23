import { createClient } from 'npm:@supabase/supabase-js@2';

const corsHeaders = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'authorization, x-client-info, apikey, content-type, x-application-name, x-supabase-api-version',
  'Access-Control-Allow-Methods': 'POST, OPTIONS'
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status,
  headers: { ...corsHeaders, 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }
});
function env(name: string): string {
  const value = Deno.env.get(name);
  if (!value) throw new Error(`Secret ${name} belum diatur.`);
  return value;
}
function uuid(value: unknown): value is string {
  return typeof value === 'string' && /^[0-9a-f-]{36}$/i.test(value);
}
function failIf(error: any) { if (error) throw error; }

async function turnCredential(secret: string, username: string): Promise<string> {
  const key = await crypto.subtle.importKey(
    'raw', new TextEncoder().encode(secret), { name: 'HMAC', hash: 'SHA-1' }, false, ['sign']
  );
  const signature = new Uint8Array(await crypto.subtle.sign('HMAC', key, new TextEncoder().encode(username)));
  let binary = '';
  for (const byte of signature) binary += String.fromCharCode(byte);
  return btoa(binary);
}

Deno.serve(async request => {
  if (request.method === 'OPTIONS') return new Response('ok', { headers: corsHeaders });
  if (request.method !== 'POST') return json({ error: 'Method not allowed' }, 405);
  try {
    const authorization = request.headers.get('Authorization') || '';
    if (!authorization.startsWith('Bearer ')) return json({ error: 'Sesi Deyandary tidak ditemukan.' }, 401);

    const admin = createClient(env('SUPABASE_URL'), env('SUPABASE_SERVICE_ROLE_KEY'), {
      auth: { persistSession: false, autoRefreshToken: false }
    });
    const { data: { user }, error: authError } = await admin.auth.getUser(authorization.slice(7));
    if (authError || !user) return json({ error: 'Sesi tidak valid.' }, 401);

    const body = await request.json().catch(() => ({}));
    const deviceId = body.device_id;
    const pairId = body.pair_id;
    if (!uuid(deviceId) || !uuid(pairId)) return json({ error: 'Identitas perangkat atau pairing tidak valid.' }, 400);

    const { data: device, error: deviceError } = await admin.from('remote_device_enrollments')
      .select('id,user_id,universe_id,state').eq('id', deviceId).eq('user_id', user.id).maybeSingle();
    if (deviceError || !device || device.state !== 'pending') {
      return json({ error: 'Perangkat ini tidak terdaftar atau sudah dicabut.' }, 403);
    }

    const { data: pair, error: pairError } = await admin.from('remote_device_pairs')
      .select('id,universe_id,device_a_id,device_b_id,user_a_id,user_b_id,state')
      .eq('id', pairId).eq('state', 'active').maybeSingle();
    if (pairError || !pair || ![pair.device_a_id, pair.device_b_id].includes(deviceId) ||
        ![pair.user_a_id, pair.user_b_id].includes(user.id) || pair.universe_id !== device.universe_id) {
      return json({ error: 'Pairing aktif untuk perangkat ini tidak ditemukan.' }, 403);
    }

    const peerDeviceId = pair.device_a_id === deviceId ? pair.device_b_id : pair.device_a_id;
    const peerUserId = pair.device_a_id === deviceId ? pair.user_b_id : pair.user_a_id;
    const { data: peer, error: peerError } = await admin.from('remote_device_enrollments')
      .select('id,user_id,state').eq('id', peerDeviceId).eq('user_id', peerUserId).maybeSingle();
    if (peerError || !peer || peer.state !== 'pending') {
      return json({ error: 'Perangkat pasangan sudah tidak tersedia.' }, 403);
    }

    const { data: memberships, error: membershipError } = await admin.from('universe_members')
      .select('user_id').eq('universe_id', pair.universe_id).in('user_id', [pair.user_a_id, pair.user_b_id]);
    failIf(membershipError);
    const members = new Set((memberships || []).map((row: any) => row.user_id));
    if (!members.has(pair.user_a_id) || !members.has(pair.user_b_id)) {
      return json({ error: 'Kedua akun harus masih menjadi anggota Universe yang sama.' }, 403);
    }

    const now = new Date();
    const nowIso = now.toISOString();
    // Keep the audit table bounded; only expired leases are eligible for cleanup.
    await admin.from('remote_device_ice_leases').delete().lt('expires_at', nowIso);
    // The database claim is serialized per device, so concurrent requests cannot bypass the cap.
    const turnUrlsSetting = Deno.env.get('TURN_URLS')?.trim() || '';
    const turnSecret = Deno.env.get('TURN_SHARED_SECRET') || '';
    // A project can start with direct STUN connectivity while its own TURN relay
    // is being provisioned. Never block a valid P2P attempt just because TURN is absent.
    if (!turnUrlsSetting && !turnSecret) {
      return json({
        expires_at: Math.floor(Date.now() / 1000) + 300,
        relay_available: false,
        ice_servers: [{ urls: ['stun:stun.l.google.com:19302'] }]
      });
    }
    if (!turnUrlsSetting || !turnSecret) {
      return json({ error: 'TURN_URLS dan TURN_SHARED_SECRET harus dikonfigurasi bersama.' }, 503);
    }

    const configuredTtl = Number(Deno.env.get('TURN_TTL_SECONDS') || '600');
    const ttl = Number.isFinite(configuredTtl)
      ? Math.min(900, Math.max(120, Math.floor(configuredTtl)))
      : 600;
    const urls = turnUrlsSetting.split(',').map(value => value.trim()).filter(Boolean);
    if (!urls.length || urls.some(value => !/^turns?:/i.test(value))) {
      return json({ error: 'TURN_URLS harus berisi satu atau lebih URL TURN yang valid.' }, 503);
    }
    const expiresAt = Math.floor(Date.now() / 1000) + ttl;
    const username = `${expiresAt}:${user.id}:${device.id}`;
    const credential = await turnCredential(turnSecret, username);

    const { data: leaseClaimed, error: leaseError } = await admin.rpc('claim_remote_device_ice_lease', {
      p_pair_id: pair.id,
      p_device_id: device.id,
      p_user_id: user.id,
      p_expires_at: new Date(expiresAt * 1000).toISOString(),
      p_max_requests: 10,
      p_window_seconds: 60
    });
    failIf(leaseError);
    if (leaseClaimed !== true) {
      return json({ error: 'Terlalu banyak permintaan konfigurasi jaringan. Coba lagi sebentar.' }, 429);
    }

    return json({
      expires_at: expiresAt,
      relay_available: true,
      ice_servers: [
        { urls: ['stun:stun.l.google.com:19302'] },
        { urls, username, credential }
      ]
    });
  } catch (error) {
    console.error('native-device-ice-config error', error);
    return json({ error: error instanceof Error ? error.message : 'Konfigurasi ICE gagal.' }, 500);
  }
});
