-- Short-lived, server-authorized WebRTC signaling inbox.
-- SDP/ICE only: media, screen frames and file bytes never pass through this table.
begin;

create table if not exists public.remote_device_signals (
  id uuid primary key default gen_random_uuid(),
  pair_id uuid not null references public.remote_device_pairs(id) on delete cascade,
  sender_device_id uuid not null references public.remote_device_enrollments(id) on delete cascade,
  recipient_device_id uuid not null references public.remote_device_enrollments(id) on delete cascade,
  sender_user_id uuid not null references public.profiles(id) on delete cascade,
  recipient_user_id uuid not null references public.profiles(id) on delete cascade,
  kind text not null check (kind in ('offer','answer','ice')),
  payload jsonb not null,
  expires_at timestamptz not null default (now() + interval '5 minutes'),
  consumed_at timestamptz,
  created_at timestamptz not null default now(),
  constraint remote_signal_distinct_devices check (sender_device_id <> recipient_device_id),
  constraint remote_signal_distinct_users check (sender_user_id <> recipient_user_id),
  constraint remote_signal_payload_size check (octet_length(payload::text) <= 49152)
);

create index if not exists idx_remote_signals_inbox
  on public.remote_device_signals(recipient_device_id, created_at)
  where consumed_at is null;
create index if not exists idx_remote_signals_expiry
  on public.remote_device_signals(expires_at);

alter table public.remote_device_signals enable row level security;
revoke all on public.remote_device_signals from anon, authenticated;
-- Intentionally no client policies or grants. Only the Edge Function service role can access signals.

notify pgrst, 'reload schema';
commit;
