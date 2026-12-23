-- Server-verified, two-sided native device pairing.
-- Only the Edge Function service role may mutate sessions and active pairs.
begin;

create table if not exists public.remote_device_pairing_sessions (
  id uuid primary key default gen_random_uuid(),
  universe_id uuid not null references public.universes(id) on delete cascade,
  initiator_device_id uuid not null references public.remote_device_enrollments(id) on delete cascade,
  target_device_id uuid not null references public.remote_device_enrollments(id) on delete cascade,
  initiator_user_id uuid not null references public.profiles(id) on delete cascade,
  target_user_id uuid not null references public.profiles(id) on delete cascade,
  initiator_nonce text not null,
  target_nonce text not null,
  initiator_ephemeral_key text,
  target_ephemeral_key text,
  initiator_signature text,
  target_signature text,
  state text not null default 'awaiting_keys'
    check (state in ('awaiting_keys','awaiting_proofs','paired','expired','revoked')),
  expires_at timestamptz not null,
  paired_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint remote_pair_distinct_devices check (initiator_device_id <> target_device_id),
  constraint remote_pair_distinct_users check (initiator_user_id <> target_user_id),
  constraint remote_pair_nonce_lengths check (
    char_length(initiator_nonce) between 40 and 60
    and char_length(target_nonce) between 40 and 60
  ),
  constraint remote_pair_ephemeral_lengths check (
    initiator_ephemeral_key is null or char_length(initiator_ephemeral_key) between 80 and 2000
  ),
  constraint remote_pair_target_ephemeral_lengths check (
    target_ephemeral_key is null or char_length(target_ephemeral_key) between 80 and 2000
  ),
  constraint remote_pair_signature_lengths check (
    initiator_signature is null or char_length(initiator_signature) between 40 and 500
  ),
  constraint remote_pair_target_signature_lengths check (
    target_signature is null or char_length(target_signature) between 40 and 500
  )
);

create index if not exists idx_remote_pair_target_pending
  on public.remote_device_pairing_sessions(target_device_id, state, expires_at);
create index if not exists idx_remote_pair_initiator_recent
  on public.remote_device_pairing_sessions(initiator_user_id, created_at desc);

create table if not exists public.remote_device_pairs (
  id uuid primary key default gen_random_uuid(),
  universe_id uuid not null references public.universes(id) on delete cascade,
  device_a_id uuid not null references public.remote_device_enrollments(id) on delete cascade,
  device_b_id uuid not null references public.remote_device_enrollments(id) on delete cascade,
  user_a_id uuid not null references public.profiles(id) on delete cascade,
  user_b_id uuid not null references public.profiles(id) on delete cascade,
  session_id uuid not null unique references public.remote_device_pairing_sessions(id) on delete restrict,
  state text not null default 'active' check (state in ('active','revoked')),
  paired_at timestamptz not null default now(),
  revoked_at timestamptz,
  constraint remote_device_pair_order check (device_a_id < device_b_id),
  constraint remote_device_pair_distinct_users check (user_a_id <> user_b_id),
  constraint remote_device_pair_revocation check (
    (state = 'active' and revoked_at is null)
    or (state = 'revoked' and revoked_at is not null)
  ),
  unique(device_a_id, device_b_id)
);

create index if not exists idx_remote_device_pairs_universe
  on public.remote_device_pairs(universe_id, state, paired_at desc);

alter table public.remote_device_pairing_sessions enable row level security;
alter table public.remote_device_pairs enable row level security;

drop policy if exists "remote_pair_sessions_select_universe_member" on public.remote_device_pairing_sessions;
create policy "remote_pair_sessions_select_universe_member"
on public.remote_device_pairing_sessions for select to authenticated
using (public.is_universe_member(universe_id));

drop policy if exists "remote_pairs_select_universe_member" on public.remote_device_pairs;
create policy "remote_pairs_select_universe_member"
on public.remote_device_pairs for select to authenticated
using (public.is_universe_member(universe_id));

revoke all on public.remote_device_pairing_sessions from anon, authenticated;
revoke all on public.remote_device_pairs from anon, authenticated;
grant select on public.remote_device_pairing_sessions to authenticated;
grant select on public.remote_device_pairs to authenticated;

notify pgrst, 'reload schema';
commit;
