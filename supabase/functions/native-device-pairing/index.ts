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
const DOMAIN = 'Deyandary/native-device-pairing/v1';

function requiredEnv(name: string): string {
  const value = Deno.env.get(name);
  if (!value) throw new Error(`Secret ${name} belum diatur.`);
  return value;
}
function decode64(value: string): Uint8Array {
  const normalized = value.replace(/-/g, '+').replace(/_/g, '/');
  const binary = atob(normalized + '='.repeat((4 - normalized.length % 4) % 4));
  return Uint8Array.from(binary, char => char.charCodeAt(0));
}
function encode64(value: Uint8Array): string {
  let binary = '';
  for (const byte of value) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}
function randomNonce(): string {
  return encode64(crypto.getRandomValues(new Uint8Array(32)));
}
function derEcdsaToP1363(signature: Uint8Array): Uint8Array {
  // Android Signature returns ASN.1 DER; WebCrypto ECDSA verification expects r||s.
  if (signature.length < 8 || signature[0] !== 0x30) throw new Error('Format tanda tangan tidak valid.');
  let offset = 2;
  if (signature[1] & 0x80) {
    const lengthBytes = signature[1] & 0x7f;
    offset = 2 + lengthBytes;
  }
  const readInteger = (): Uint8Array => {
    if (signature[offset++] !== 0x02) throw new Error('Komponen tanda tangan tidak valid.');
    const length = signature[offset++];
    let value = signature.slice(offset, offset + length);
    offset += length;
    while (value.length > 32 && value[0] === 0) value = value.slice(1);
    if (value.length > 32) throw new Error('Panjang tanda tangan tidak valid.');
    const padded = new Uint8Array(32);
    padded.set(value, 32 - value.length);
    return padded;
  };
  const r = readInteger();
  const s = readInteger();
  const result = new Uint8Array(64);
  result.set(r, 0);
  result.set(s, 32);
  return result;
}
async function validateEphemeralKey(encoded: string): Promise<void> {
  const bytes = decode64(encoded);
  if (bytes.length < 80 || bytes.length > 2000) throw new Error('Kunci sesi tidak valid.');
  await crypto.subtle.importKey('spki', bytes, { name: 'ECDH', namedCurve: 'P-256' }, false, []);
}
function transcriptFor(session: any): Uint8Array {
  // Fixed-position JSON array is the canonical signed transcript for both peers.
  const canonical = JSON.stringify([
    DOMAIN,
    session.id,
    session.universe_id,
    session.initiator_device_id,
    session.target_device_id,
    session.initiator_user_id,
    session.target_user_id,
    session.initiator_nonce,
    session.target_nonce,
    session.initiator_ephemeral_key,
    session.target_ephemeral_key,
    session.expires_at
  ]);
  return new TextEncoder().encode(canonical);
}
async function verifyDeviceSignature(publicKeyBase64: string, transcript: Uint8Array, signatureBase64: string): Promise<boolean> {
  const key = await crypto.subtle.importKey(
    'spki',
    decode64(publicKeyBase64),
    { name: 'ECDSA', namedCurve: 'P-256' },
    false,
    ['verify']
  );
  const der = decode64(signatureBase64);
  const raw = derEcdsaToP1363(der);
  return await crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, key, raw, transcript);
}
function failIf(error: any) { if (error) throw error; }
function expired(session: any): boolean { return new Date(session.expires_at).getTime() <= Date.now(); }

async function finalizeIfComplete(admin: any, session: any) {
  if (session.state === 'paired') return session;
  if (session.state !== 'awaiting_proofs' || !session.initiator_signature || !session.target_signature) return session;

  // The database function locks the session and both enrollments, then checks
  // current Universe membership and writes the active pair in one transaction.
  const { data: finalized, error: finalizeError } = await admin.rpc(
    'finalize_native_device_pairing',
    { p_session_id: session.id }
  );
  failIf(finalizeError);

  const { data: latest, error: readError } = await admin.from('remote_device_pairing_sessions')
    .select('*').eq('id', session.id).single();
  failIf(readError);
  if (finalized === false && latest.state === 'awaiting_proofs') {
    throw new Error('Pairing belum dapat difinalisasi. Periksa kembali status kedua perangkat.');
  }
  return latest;
}


const TRANSPORT_DOMAIN = 'Deyandary/native-device-transport-rekey/v1';
function transportTranscriptFor(session: any): Uint8Array {
  return new TextEncoder().encode(JSON.stringify([
    TRANSPORT_DOMAIN, 'transport_rekey', session.id, session.pair_id,
    session.prior_transport_session_id || '', session.universe_id,
    session.initiator_device_id, session.target_device_id,
    session.initiator_user_id, session.target_user_id,
    session.initiator_nonce, session.target_nonce,
    session.initiator_ephemeral_key, session.target_ephemeral_key, session.expires_at
  ]));
}
async function finalizeTransportIfComplete(admin: any, session: any) {
  if (session.state === 'active') return session;
  if (session.state !== 'awaiting_proofs' || !session.initiator_signature || !session.target_signature) return session;
  const { data, error } = await admin.rpc('finalize_native_device_transport_rekey', {
    p_session_id: session.id, p_pair_id: session.pair_id
  });
  failIf(error);
  const { data: latest, error: readError } = await admin.from('remote_device_transport_sessions')
    .select('*').eq('id', session.id).single();
  failIf(readError);
  if (data === false && latest.state === 'awaiting_proofs') throw new Error('Sesi transport belum dapat diaktifkan.');
  return latest;
}

Deno.serve(async request => {
  if (request.method === 'OPTIONS') return new Response('ok', { headers: corsHeaders });
  if (request.method !== 'POST') return json({ error: 'Method not allowed' }, 405);
  try {
    const authorization = request.headers.get('Authorization') || '';
    if (!authorization.startsWith('Bearer ')) return json({ error: 'Sesi Deyandary tidak ditemukan.' }, 401);
    const admin = createClient(requiredEnv('SUPABASE_URL'), requiredEnv('SUPABASE_SERVICE_ROLE_KEY'), {
      auth: { persistSession: false, autoRefreshToken: false }
    });
    const token = authorization.slice('Bearer '.length);
    const { data: { user }, error: authError } = await admin.auth.getUser(token);
    if (authError || !user) return json({ error: 'Sesi tidak valid.' }, 401);

    const body = await request.json().catch(() => ({}));
    const action = String(body.action || '');

    if (action === 'begin') {
      const initiatorDeviceId = String(body.device_id || '');
      const targetDeviceId = String(body.target_device_id || '');
      if (!/^[0-9a-f-]{36}$/i.test(initiatorDeviceId) || !/^[0-9a-f-]{36}$/i.test(targetDeviceId) || initiatorDeviceId === targetDeviceId) {
        return json({ error: 'Perangkat pairing tidak valid.' }, 400);
      }
      const { data: initiator, error: initiatorError } = await admin.from('remote_device_enrollments')
        .select('id,universe_id,user_id,state').eq('id', initiatorDeviceId).eq('user_id', user.id).maybeSingle();
      if (initiatorError || !initiator || initiator.state !== 'pending') return json({ error: 'Perangkat ini belum terdaftar atau sudah dicabut.' }, 403);
      const { data: target, error: targetError } = await admin.from('remote_device_enrollments')
        .select('id,universe_id,user_id,state').eq('id', targetDeviceId).eq('universe_id', initiator.universe_id).maybeSingle();
      if (targetError || !target || target.state !== 'pending' || target.user_id === user.id) return json({ error: 'Perangkat pasangan tidak tersedia untuk pairing.' }, 404);
      const { data: memberships, error: membershipError } = await admin.from('universe_members').select('user_id')
        .eq('universe_id', initiator.universe_id)
        .in('user_id', [initiator.user_id, target.user_id]);
      failIf(membershipError);
      const activeMembers = new Set((memberships || []).map((row: any) => row.user_id));
      if (!activeMembers.has(initiator.user_id) || !activeMembers.has(target.user_id)) {
        return json({ error: 'Kedua akun harus masih menjadi anggota Universe yang sama.' }, 403);
      }
      const { count } = await admin.from('remote_device_pairing_sessions').select('id', { count: 'exact', head: true })
        .eq('initiator_user_id', user.id).in('state', ['awaiting_keys', 'awaiting_proofs']).gt('expires_at', new Date().toISOString());
      if ((count || 0) >= 5) return json({ error: 'Terlalu banyak sesi pairing aktif. Coba lagi setelah beberapa saat.' }, 429);
      const expiresAt = new Date(Date.now() + 5 * 60 * 1000).toISOString();
      const { data: session, error } = await admin.from('remote_device_pairing_sessions').insert({
        universe_id: initiator.universe_id,
        initiator_device_id: initiator.id,
        target_device_id: target.id,
        initiator_user_id: user.id,
        target_user_id: target.user_id,
        initiator_nonce: randomNonce(),
        target_nonce: randomNonce(),
        expires_at: expiresAt
      }).select('*').single();
      failIf(error);
      return json({ session });
    }

    if (action === 'list_pending') {
      const deviceId = String(body.device_id || '');
      const { data: device } = await admin.from('remote_device_enrollments').select('id,user_id')
        .eq('id', deviceId).eq('user_id', user.id).maybeSingle();
      if (!device) return json({ error: 'Perangkat tidak ditemukan.' }, 404);
      const { data, error } = await admin.from('remote_device_pairing_sessions').select('*')
        .eq('target_device_id', deviceId).in('state', ['awaiting_keys', 'awaiting_proofs'])
        .gt('expires_at', new Date().toISOString()).order('created_at', { ascending: false }).limit(10);
      failIf(error);
      return json({ sessions: data || [] });
    }

    if (action === 'list_pairs') {
      const deviceId = String(body.device_id || '');
      const { data: device, error: deviceError } = await admin.from('remote_device_enrollments')
        .select('id,user_id,universe_id,state').eq('id', deviceId).eq('user_id', user.id).maybeSingle();
      if (deviceError || !device || device.state !== 'pending') {
        return json({ error: 'Perangkat tidak ditemukan atau sudah dicabut.' }, 403);
      }

      const [asDeviceA, asDeviceB] = await Promise.all([
        admin.from('remote_device_pairs').select('id,universe_id,device_a_id,device_b_id,user_a_id,user_b_id,session_id,active_transport_session_id,paired_at')
          .eq('device_a_id', deviceId).eq('state', 'active'),
        admin.from('remote_device_pairs').select('id,universe_id,device_a_id,device_b_id,user_a_id,user_b_id,session_id,active_transport_session_id,paired_at')
          .eq('device_b_id', deviceId).eq('state', 'active')
      ]);
      failIf(asDeviceA.error);
      failIf(asDeviceB.error);
      const candidates = [...(asDeviceA.data || []), ...(asDeviceB.data || [])];
      if (!candidates.length) return json({ pairs: [] });

      const peerIds = [...new Set(candidates.map((pair: any) =>
        pair.device_a_id === deviceId ? pair.device_b_id : pair.device_a_id
      ))];
      const { data: peers, error: peersError } = await admin.from('remote_device_enrollments')
        .select('id,user_id,device_name,state,key_fingerprint')
        .in('id', peerIds).eq('state', 'pending');
      failIf(peersError);
      const peerById = new Map((peers || []).map((peer: any) => [peer.id, peer]));
      const userIds = [...new Set(candidates.flatMap((pair: any) => [pair.user_a_id, pair.user_b_id]))];
      const universeIds = [...new Set(candidates.map((pair: any) => pair.universe_id))];
      const { data: memberships, error: membershipError } = await admin.from('universe_members')
        .select('universe_id,user_id').in('universe_id', universeIds).in('user_id', userIds);
      failIf(membershipError);
      const membershipSet = new Set((memberships || []).map((row: any) => `${row.universe_id}:${row.user_id}`));

      const pairs = candidates.flatMap((pair: any) => {
        const peerId = pair.device_a_id === deviceId ? pair.device_b_id : pair.device_a_id;
        const peer = peerById.get(peerId);
        if (!peer || peer.user_id !== (pair.device_a_id === deviceId ? pair.user_b_id : pair.user_a_id)) return [];
        if (!membershipSet.has(`${pair.universe_id}:${pair.user_a_id}`) ||
            !membershipSet.has(`${pair.universe_id}:${pair.user_b_id}`)) return [];
        return [{ ...pair, peer_device: peer }];
      });
      return json({ pairs });
    }

    if (action === 'status' || action === 'publish_ephemeral' || action === 'prove') {
      const sessionId = String(body.session_id || '');
      if (!/^[0-9a-f-]{36}$/i.test(sessionId)) return json({ error: 'Sesi pairing tidak valid.' }, 400);
      const { data: session, error } = await admin.from('remote_device_pairing_sessions').select('*').eq('id', sessionId).maybeSingle();
      if (error || !session || ![session.initiator_user_id, session.target_user_id].includes(user.id)) return json({ error: 'Sesi pairing tidak ditemukan.' }, 404);
      if (expired(session) && !['paired', 'revoked', 'expired'].includes(session.state)) {
        await admin.from('remote_device_pairing_sessions').update({ state: 'expired' }).eq('id', session.id);
        return json({ error: 'Sesi pairing kedaluwarsa. Buat sesi baru.' }, 410);
      }
      if (action === 'status') {
        const completed = await finalizeIfComplete(admin, session);
        return json({ session: completed, paired: completed.state === 'paired' });
      }

      const deviceId = String(body.device_id || '');
      const isInitiator = deviceId === session.initiator_device_id && user.id === session.initiator_user_id;
      const isTarget = deviceId === session.target_device_id && user.id === session.target_user_id;
      if (!isInitiator && !isTarget) return json({ error: 'Perangkat bukan bagian dari sesi ini.' }, 403);

      if (action === 'publish_ephemeral') {
        if (session.state !== 'awaiting_keys') return json({ error: 'Sesi tidak sedang menerima kunci sementara.' }, 409);
        const ephemeral = String(body.ephemeral_public_key || '');
        await validateEphemeralKey(ephemeral);
        const column = isInitiator ? 'initiator_ephemeral_key' : 'target_ephemeral_key';
        const { error: updateError } = await admin.from('remote_device_pairing_sessions')
          .update({ [column]: ephemeral }).eq('id', session.id).eq('state', 'awaiting_keys');
        failIf(updateError);
        const { data: latest, error: latestError } = await admin.from('remote_device_pairing_sessions').select('*').eq('id', session.id).single();
        failIf(latestError);
        if (latest.initiator_ephemeral_key && latest.target_ephemeral_key) {
          const { error: stateError } = await admin.from('remote_device_pairing_sessions')
            .update({ state: 'awaiting_proofs' }).eq('id', session.id).eq('state', 'awaiting_keys');
          failIf(stateError);
        }
        const { data: refreshed } = await admin.from('remote_device_pairing_sessions').select('*').eq('id', session.id).single();
        return json({ session: refreshed });
      }

      if (action === 'prove') {
        if (session.state !== 'awaiting_proofs' || !session.initiator_ephemeral_key || !session.target_ephemeral_key) {
          return json({ error: 'Kedua HP belum mengirim kunci sesi.' }, 409);
        }
        const signature = String(body.signature || '');
        if (signature.length < 40 || signature.length > 500) return json({ error: 'Bukti tanda tangan tidak valid.' }, 400);
        const { data: device, error: deviceError } = await admin.from('remote_device_enrollments')
          .select('id,public_key,state').eq('id', deviceId).eq('user_id', user.id).maybeSingle();
        if (deviceError || !device || device.state !== 'pending') return json({ error: 'Identitas perangkat tidak tersedia.' }, 403);
        const transcript = transcriptFor(session);
        const valid = await verifyDeviceSignature(device.public_key, transcript, signature);
        if (!valid) return json({ error: 'Tanda tangan perangkat tidak cocok. Pairing ditolak.' }, 403);
        const column = isInitiator ? 'initiator_signature' : 'target_signature';
        const { error: proofError } = await admin.from('remote_device_pairing_sessions')
          .update({ [column]: signature }).eq('id', session.id).eq('state', 'awaiting_proofs');
        failIf(proofError);
        const { data: latest, error: latestError } = await admin.from('remote_device_pairing_sessions').select('*').eq('id', session.id).single();
        failIf(latestError);
        const completed = await finalizeIfComplete(admin, latest);
        return json({ paired: completed.state === 'paired', session: completed });

      }
    }


    if (action === 'begin_transport') {
      const pairId = String(body.pair_id || ''), deviceId = String(body.device_id || '');
      if (!/^[0-9a-f-]{36}$/i.test(pairId) || !/^[0-9a-f-]{36}$/i.test(deviceId)) return json({ error: 'Identitas pasangan transport tidak valid.' }, 400);
      const { data: pair, error: pairError } = await admin.from('remote_device_pairs').select('*').eq('id', pairId).eq('state', 'active').maybeSingle();
      if (pairError || !pair || ![pair.user_a_id, pair.user_b_id].includes(user.id)) return json({ error: 'Pasangan tepercaya tidak ditemukan.' }, 404);
      const isA = pair.device_a_id === deviceId && pair.user_a_id === user.id;
      const isB = pair.device_b_id === deviceId && pair.user_b_id === user.id;
      if (!isA && !isB) return json({ error: 'Perangkat ini bukan bagian dari pasangan tepercaya.' }, 403);
      const initiator = isA ? { id: pair.device_a_id, user_id: pair.user_a_id } : { id: pair.device_b_id, user_id: pair.user_b_id };
      const target = isA ? { id: pair.device_b_id, user_id: pair.user_b_id } : { id: pair.device_a_id, user_id: pair.user_a_id };
      const { data: enrollments, error: enrollmentError } = await admin.from('remote_device_enrollments').select('id,user_id,universe_id,state').in('id', [initiator.id, target.id]);
      failIf(enrollmentError);
      const byId = new Map((enrollments || []).map((row: any) => [row.id, row]));
      const own = byId.get(initiator.id), peer = byId.get(target.id);
      if (!own || !peer || own.user_id !== initiator.user_id || peer.user_id !== target.user_id || own.universe_id !== pair.universe_id || peer.universe_id !== pair.universe_id || own.state !== 'pending' || peer.state !== 'pending') return json({ error: 'Salah satu perangkat sudah tidak terdaftar.' }, 403);
      const { data: members, error: membersError } = await admin.from('universe_members').select('user_id').eq('universe_id', pair.universe_id).in('user_id', [initiator.user_id, target.user_id]);
      failIf(membersError);
      const memberIds = new Set((members || []).map((row: any) => row.user_id));
      if (!memberIds.has(initiator.user_id) || !memberIds.has(target.user_id)) return json({ error: 'Kedua akun harus masih menjadi anggota Universe yang sama.' }, 403);
      const { data: session, error } = await admin.from('remote_device_transport_sessions').insert({
        pair_id: pair.id, prior_transport_session_id: pair.active_transport_session_id || null,
        universe_id: pair.universe_id, initiator_device_id: initiator.id, target_device_id: target.id,
        initiator_user_id: initiator.user_id, target_user_id: target.user_id,
        initiator_nonce: randomNonce(), target_nonce: randomNonce(),
        expires_at: new Date(Date.now() + 5 * 60 * 1000).toISOString()
      }).select('*').single();
      if (error?.code === '23505') return json({ error: 'Negosiasi sesi aman sedang berlangsung.' }, 409);
      failIf(error);
      return json({ session });
    }

    if (action === 'list_transport_pending') {
      const deviceId = String(body.device_id || '');
      const { data: device, error: deviceError } = await admin.from('remote_device_enrollments').select('id,user_id,state').eq('id', deviceId).eq('user_id', user.id).maybeSingle();
      if (deviceError || !device || device.state !== 'pending') return json({ error: 'Perangkat tidak ditemukan atau dicabut.' }, 403);
      const { data, error } = await admin.from('remote_device_transport_sessions').select('*').or(`initiator_device_id.eq.${deviceId},target_device_id.eq.${deviceId}`).in('state', ['awaiting_keys', 'awaiting_proofs']).gt('expires_at', new Date().toISOString()).order('created_at', { ascending: false }).limit(5);
      failIf(error);
      return json({ sessions: data || [] });
    }

    if (action === 'transport_status' || action === 'publish_transport_ephemeral' || action === 'prove_transport') {
      const sessionId = String(body.session_id || '');
      if (!/^[0-9a-f-]{36}$/i.test(sessionId)) return json({ error: 'Sesi transport tidak valid.' }, 400);
      const { data: session, error } = await admin.from('remote_device_transport_sessions').select('*').eq('id', sessionId).maybeSingle();
      if (error || !session || ![session.initiator_user_id, session.target_user_id].includes(user.id)) return json({ error: 'Sesi transport tidak ditemukan.' }, 404);
      if (expired(session) && ['awaiting_keys', 'awaiting_proofs'].includes(session.state)) {
        await admin.from('remote_device_transport_sessions').update({ state: 'expired' }).eq('id', session.id).in('state', ['awaiting_keys', 'awaiting_proofs']);
        return json({ error: 'Negosiasi sesi aman kedaluwarsa. Coba lagi.' }, 410);
      }
      if (action === 'transport_status') {
        const latest = await finalizeTransportIfComplete(admin, session);
        return json({ session: latest, active: latest.state === 'active' });
      }
      const deviceId = String(body.device_id || '');
      const isInitiator = deviceId === session.initiator_device_id && user.id === session.initiator_user_id;
      const isTarget = deviceId === session.target_device_id && user.id === session.target_user_id;
      if (!isInitiator && !isTarget) return json({ error: 'Perangkat bukan bagian dari negosiasi ini.' }, 403);
      const { data: pair, error: pairError } = await admin.from('remote_device_pairs').select('id,state,active_transport_session_id').eq('id', session.pair_id).maybeSingle();
      if (pairError || !pair || pair.state !== 'active' || (pair.active_transport_session_id || null) !== (session.prior_transport_session_id || null)) {
        await admin.from('remote_device_transport_sessions').update({ state: 'revoked' }).eq('id', session.id).in('state', ['awaiting_keys', 'awaiting_proofs']);
        return json({ error: 'Pasangan tepercaya berubah atau sudah dicabut.' }, 403);
      }
      if (action === 'publish_transport_ephemeral') {
        if (session.state !== 'awaiting_keys') return json({ error: 'Sesi tidak menerima kunci sementara.' }, 409);
        const ephemeral = String(body.ephemeral_public_key || '');
        await validateEphemeralKey(ephemeral);
        const column = isInitiator ? 'initiator_ephemeral_key' : 'target_ephemeral_key';
        const { error: updateError } = await admin.from('remote_device_transport_sessions').update({ [column]: ephemeral }).eq('id', session.id).eq('state', 'awaiting_keys');
        failIf(updateError);
        const { data: latest, error: readError } = await admin.from('remote_device_transport_sessions').select('*').eq('id', session.id).single();
        failIf(readError);
        if (latest.initiator_ephemeral_key && latest.target_ephemeral_key) {
          const { error: stateError } = await admin.from('remote_device_transport_sessions').update({ state: 'awaiting_proofs' }).eq('id', session.id).eq('state', 'awaiting_keys');
          failIf(stateError);
        }
        const { data: refreshed, error: refreshError } = await admin.from('remote_device_transport_sessions').select('*').eq('id', session.id).single();
        failIf(refreshError);
        return json({ session: refreshed });
      }
      if (action === 'prove_transport') {
        if (session.state !== 'awaiting_proofs' || !session.initiator_ephemeral_key || !session.target_ephemeral_key) return json({ error: 'Kedua HP belum mengirim kunci sesi transport.' }, 409);
        const signature = String(body.signature || '');
        if (signature.length < 40 || signature.length > 500) return json({ error: 'Bukti tanda tangan tidak valid.' }, 400);
        const { data: device, error: deviceError } = await admin.from('remote_device_enrollments').select('id,public_key,state').eq('id', deviceId).eq('user_id', user.id).maybeSingle();
        if (deviceError || !device || device.state !== 'pending') return json({ error: 'Identitas perangkat tidak tersedia.' }, 403);
        const valid = await verifyDeviceSignature(device.public_key, transportTranscriptFor(session), signature);
        if (!valid) return json({ error: 'Tanda tangan transport tidak cocok. Negosiasi ditolak.' }, 403);
        const column = isInitiator ? 'initiator_signature' : 'target_signature';
        const { error: proofError } = await admin.from('remote_device_transport_sessions').update({ [column]: signature }).eq('id', session.id).eq('state', 'awaiting_proofs');
        failIf(proofError);
        const { data: latest, error: latestError } = await admin.from('remote_device_transport_sessions').select('*').eq('id', session.id).single();
        failIf(latestError);
        const completed = await finalizeTransportIfComplete(admin, latest);
        return json({ active: completed.state === 'active', session: completed });
      }
    }

    if (action === 'revoke_pair') {
      const pairId = String(body.pair_id || '');
      const { data: pair, error } = await admin.from('remote_device_pairs').select('*').eq('id', pairId).maybeSingle();
      if (error || !pair || ![pair.user_a_id, pair.user_b_id].includes(user.id)) return json({ error: 'Pasangan perangkat tidak ditemukan.' }, 404);
      const { error: revokeError } = await admin.from('remote_device_pairs')
        .update({ state: 'revoked', revoked_at: new Date().toISOString() }).eq('id', pair.id);
      failIf(revokeError);
      await admin.from('remote_device_pairing_sessions').update({ state: 'revoked' }).eq('id', pair.session_id);
      await admin.from('remote_device_transport_sessions').update({ state: 'revoked' }).eq('pair_id', pair.id).in('state', ['awaiting_keys', 'awaiting_proofs']);
      return json({ revoked: true });
    }

    return json({ error: 'Aksi pairing tidak dikenal.' }, 400);
  } catch (error) {
    console.error('native-device-pairing error', error);
    return json({ error: error instanceof Error ? error.message : 'Pairing gagal.' }, 500);
  }
});
