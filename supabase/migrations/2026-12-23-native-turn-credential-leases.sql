-- Audit trail and per-device rate limit for short-lived TURN credentials.
begin;

create table if not exists public.remote_device_ice_leases (
  id uuid primary key default gen_random_uuid(),
  pair_id uuid not null references public.remote_device_pairs(id) on delete cascade,
  device_id uuid not null references public.remote_device_enrollments(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  expires_at timestamptz not null,
  created_at timestamptz not null default now()
);

create index if not exists idx_remote_ice_leases_device_created
  on public.remote_device_ice_leases(device_id, created_at desc);
create index if not exists idx_remote_ice_leases_expiry
  on public.remote_device_ice_leases(expires_at);

alter table public.remote_device_ice_leases enable row level security;
revoke all on public.remote_device_ice_leases from anon, authenticated;

notify pgrst, 'reload schema';
commit;
