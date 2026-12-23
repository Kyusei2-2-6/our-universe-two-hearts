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
function requiredEnv(name: string): string {
  const value = Deno.env.get(name);
  if (!value) throw new Error(`Secret ${name} belum diatur.`);
  return value;
}
function failIf(error: any) { if (error) throw error; }
function uuid(value: unknown): value is string {
  return typeof value === 'string' && /^[0-9a-f-]{36}$/i.test(value);
}
function validPayload(kind: string, payload: any): boolean {
  if (!payload || typeof payload !== 'object' || Array.isArray(payload)) return false;
  if (kind === 'offer' || kind === 'answer') {
    return payload.type === kind && typeof payload.sdp === 'string' &&
      payload.sdp.length > 0 && payload.sdp.length <= 40_000;
  }
  if (kind === 'ice') {
    return typeof payload.candidate === 'string' && payload.candidate.length > 0 &&
      payload.candidate.length <= 8_000 &&
      (payload.sdpMid === null || typeof payload.sdpMid === 'string') &&
      (payload.sdpMLineIndex === null || Number.isInteger(payload.sdpMLineIndex));
  }
  return false;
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
    const { data: { user }, error: authError } = await admin.auth.getUser(authorization.slice(7));
    if (authError || !user) return json({ error: 'Sesi tidak valid.' }, 401);

    const body = await request.json().catch(() => ({}));
    const action = String(body.action || '');
    if (!['send','poll','ack'].includes(action)) return json({ error: 'Aksi signaling tidak dikenal.' }, 400);
    const deviceId = body.device_id;
    if (!uuid(deviceId)) return json({ error: 'ID perangkat tidak valid.' }, 400);

    const { data: device, error: deviceError } = await admin.from('remote_device_enrollments')
      .select('id,user_id,state').eq('id', deviceId).eq('user_id', user.id).maybeSingle();
    if (deviceError || !device || device.state !== 'pending') return json({ error: 'Perangkat tidak terdaftar atau sudah dicabut.' }, 403);

    if (action === 'poll') {
      const now = new Date().toISOString();
      let inboxQuery = admin.from('remote_device_signals')
        .select('id,pair_id,sender_device_id,kind,payload,created_at,expires_at')
        .eq('recipient_device_id', deviceId).is('consumed_at', null)
        .gt('expires_at', now);
      if (uuid(body.pair_id)) inboxQuery = inboxQuery.eq('pair_id', body.pair_id);
      const { data: inbox, error } = await inboxQuery
        .order('created_at', { ascending: true }).limit(50);
      failIf(error);
      if (!inbox?.length) return json({ signals: [] });

      // A queued offer/answer/ICE item must not outlive the trust relationship.
      // Re-check the pair and both current Universe memberships at read time,
      // not only when the sender originally enqueued the signal.
      const pairIds = [...new Set(inbox.map((signal: any) => signal.pair_id))];
      const { data: pairs, error: pairError } = await admin.from('remote_device_pairs')
        .select('id,universe_id,device_a_id,device_b_id,user_a_id,user_b_id')
        .in('id', pairIds).eq('state', 'active');
      failIf(pairError);
      if (!pairs?.length) return json({ signals: [] });

      const pairById = new Map(pairs.map((pair: any) => [pair.id, pair]));
      const userIds = [...new Set(pairs.flatMap((pair: any) => [pair.user_a_id, pair.user_b_id]))];
      const universeIds = [...new Set(pairs.map((pair: any) => pair.universe_id))];
      const deviceIds = [...new Set(pairs.flatMap((pair: any) => [pair.device_a_id, pair.device_b_id]))];
      const [{ data: memberships, error: membershipError }, { data: enrolledDevices, error: enrolledError }] =
        await Promise.all([
          admin.from('universe_members').select('universe_id,user_id')
            .in('universe_id', universeIds).in('user_id', userIds),
          admin.from('remote_device_enrollments').select('id,user_id,universe_id,state')
            .in('id', deviceIds).eq('state', 'pending')
        ]);
      failIf(membershipError);
      failIf(enrolledError);
      const membershipKeys = new Set((memberships || []).map((row: any) => `${row.universe_id}:${row.user_id}`));
      const enrolledById = new Map((enrolledDevices || []).map((row: any) => [row.id, row]));

      const allowedSignals = inbox.filter((signal: any) => {
        const pair: any = pairById.get(signal.pair_id);
        if (!pair || ![pair.device_a_id, pair.device_b_id].includes(deviceId)) return false;
        const deviceA: any = enrolledById.get(pair.device_a_id);
        const deviceB: any = enrolledById.get(pair.device_b_id);
        if (!deviceA || !deviceB ||
            deviceA.user_id !== pair.user_a_id || deviceB.user_id !== pair.user_b_id ||
            deviceA.universe_id !== pair.universe_id || deviceB.universe_id !== pair.universe_id) return false;
        const senderIsA = pair.device_a_id === signal.sender_device_id;
        if (!senderIsA && pair.device_b_id !== signal.sender_device_id) return false;
        const senderUserId = senderIsA ? pair.user_a_id : pair.user_b_id;
        const recipientUserId = pair.device_a_id === deviceId ? pair.user_a_id : pair.user_b_id;
        return senderUserId !== recipientUserId &&
          membershipKeys.has(`${pair.universe_id}:${pair.user_a_id}`) &&
          membershipKeys.has(`${pair.universe_id}:${pair.user_b_id}`);
      });
      return json({ signals: allowedSignals });
    }

    if (action === 'ack') {
      const ids = Array.isArray(body.signal_ids) ? body.signal_ids.filter(uuid).slice(0, 50) : [];
      if (!ids.length) return json({ acknowledged: 0 });
      const { data, error } = await admin.from('remote_device_signals')
        .update({ consumed_at: new Date().toISOString() })
        .eq('recipient_device_id', deviceId).in('id', ids).is('consumed_at', null)
        .select('id');
      failIf(error);
      return json({ acknowledged: data?.length || 0 });
    }

    const pairId = body.pair_id;
    const recipientDeviceId = body.recipient_device_id;
    const kind = String(body.kind || '');
    const payload = body.payload;
    if (!uuid(pairId) || !uuid(recipientDeviceId) || !['offer','answer','ice'].includes(kind) ||
        !validPayload(kind, payload) || new TextEncoder().encode(JSON.stringify(payload)).length > 48_000) {
      return json({ error: 'Payload signaling tidak valid atau terlalu besar.' }, 400);
    }

    const { data: pair, error: pairError } = await admin.from('remote_device_pairs')
      .select('id,universe_id,device_a_id,device_b_id,user_a_id,user_b_id,state')
      .eq('id', pairId).eq('state', 'active').maybeSingle();
    if (pairError || !pair || ![pair.device_a_id, pair.device_b_id].includes(deviceId) ||
        ![pair.device_a_id, pair.device_b_id].includes(recipientDeviceId) || deviceId === recipientDeviceId) {
      return json({ error: 'Pasangan perangkat aktif tidak ditemukan.' }, 403);
    }
    const senderUserId = pair.device_a_id === deviceId ? pair.user_a_id : pair.user_b_id;
    const recipientUserId = pair.device_a_id === recipientDeviceId ? pair.user_a_id : pair.user_b_id;
    if (senderUserId !== user.id) return json({ error: 'Perangkat pengirim bukan milik akun ini.' }, 403);

    const { data: recipient, error: recipientError } = await admin.from('remote_device_enrollments')
      .select('id,user_id,state').eq('id', recipientDeviceId).eq('user_id', recipientUserId).maybeSingle();
    if (recipientError || !recipient || recipient.state !== 'pending') return json({ error: 'Perangkat tujuan sudah tidak tersedia.' }, 403);

    const { data: memberships, error: membershipError } = await admin.from('universe_members')
      .select('user_id').eq('universe_id', pair.universe_id).in('user_id', [pair.user_a_id, pair.user_b_id]);
    failIf(membershipError);
    const activeMembers = new Set((memberships || []).map((row: any) => row.user_id));
    if (!activeMembers.has(pair.user_a_id) || !activeMembers.has(pair.user_b_id)) {
      return json({ error: 'Kedua akun harus masih menjadi anggota Universe yang sama.' }, 403);
    }

    const cutoff = new Date(Date.now() - 60_000).toISOString();
    const { count, error: rateError } = await admin.from('remote_device_signals')
      .select('id', { count: 'exact', head: true }).eq('sender_device_id', deviceId).gt('created_at', cutoff);
    failIf(rateError);
    if ((count || 0) >= 120) return json({ error: 'Batas pengiriman signaling tercapai. Coba lagi sebentar.' }, 429);

    // Opportunistic cleanup keeps expired/consumed signaling metadata short-lived.
    await admin.from('remote_device_signals').delete()
      .or(`expires_at.lt.${new Date().toISOString()},consumed_at.lt.${new Date(Date.now() - 60_000).toISOString()}`);

    const { data: signal, error } = await admin.from('remote_device_signals').insert({
      pair_id: pair.id,
      sender_device_id: deviceId,
      recipient_device_id: recipientDeviceId,
      sender_user_id: user.id,
      recipient_user_id: recipientUserId,
      kind,
      payload,
      expires_at: new Date(Date.now() + 5 * 60_000).toISOString()
    }).select('id,created_at,expires_at').single();
    failIf(error);
    return json({ signal });
  } catch (error) {
    console.error('native-device-signaling error', error);
    return json({ error: error instanceof Error ? error.message : 'Signaling gagal.' }, 500);
  }
});
