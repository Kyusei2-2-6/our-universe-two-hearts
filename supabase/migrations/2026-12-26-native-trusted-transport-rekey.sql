-- Fresh, two-sided transport sessions for already trusted native device pairs.
-- Pair identity remains durable; transport keys and transcripts are one-use.

begin;

create table if not exists public.remote_device_transport_sessions (
  id uuid primary key default gen_random_uuid(),
  pair_id uuid not null references public.remote_device_pairs(id) on delete cascade,
  prior_transport_session_id uuid references public.remote_device_transport_sessions(id) on delete set null,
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
    check (state in ('awaiting_keys','awaiting_proofs','active','expired','revoked')),
  expires_at timestamptz not null,
  activated_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint remote_transport_distinct_devices check (initiator_device_id <> target_device_id),
  constraint remote_transport_distinct_users check (initiator_user_id <> target_user_id),
  constraint remote_transport_nonce_lengths check (
    char_length(initiator_nonce) between 40 and 60
    and char_length(target_nonce) between 40 and 60
  ),
  constraint remote_transport_ephemeral_lengths check (
    initiator_ephemeral_key is null or char_length(initiator_ephemeral_key) between 80 and 2000
  ),
  constraint remote_transport_target_ephemeral_lengths check (
    target_ephemeral_key is null or char_length(target_ephemeral_key) between 80 and 2000
  ),
  constraint remote_transport_signature_lengths check (
    initiator_signature is null or char_length(initiator_signature) between 40 and 500
  ),
  constraint remote_transport_target_signature_lengths check (
    target_signature is null or char_length(target_signature) between 40 and 500
  )
);

alter table public.remote_device_pairs
  add column if not exists active_transport_session_id uuid
  references public.remote_device_transport_sessions(id) on delete set null;

create index if not exists idx_remote_transport_target_pending
  on public.remote_device_transport_sessions(target_device_id, state, expires_at);
create index if not exists idx_remote_transport_pair_recent
  on public.remote_device_transport_sessions(pair_id, created_at desc);

-- At most one not-yet-completed rekey negotiation per trusted pair.
create unique index if not exists idx_remote_transport_one_pending_per_pair
  on public.remote_device_transport_sessions(pair_id)
  where state in ('awaiting_keys','awaiting_proofs');

alter table public.remote_device_transport_sessions enable row level security;
revoke all on public.remote_device_transport_sessions from public, anon, authenticated;
grant all on public.remote_device_transport_sessions to service_role;

create or replace function public.finalize_native_device_transport_rekey(
  p_session_id uuid,
  p_pair_id uuid
)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_session public.remote_device_transport_sessions%rowtype;
  v_pair public.remote_device_pairs%rowtype;
  v_initiator public.remote_device_enrollments%rowtype;
  v_target public.remote_device_enrollments%rowtype;
  v_initiator_member boolean;
  v_target_member boolean;
begin
  if coalesce(auth.role(), '') <> 'service_role' then
    raise exception 'service role required';
  end if;

  select * into v_session
  from public.remote_device_transport_sessions
  where id = p_session_id and pair_id = p_pair_id
  for update;

  if not found then
    raise exception 'transport session not found';
  end if;
  if v_session.state = 'active' then
    return true;
  end if;
  if v_session.state <> 'awaiting_proofs'
     or v_session.initiator_signature is null
     or v_session.target_signature is null then
    return false;
  end if;
  if v_session.expires_at <= now() then
    update public.remote_device_transport_sessions
      set state = 'expired', updated_at = now()
      where id = v_session.id;
    return false;
  end if;

  select * into v_pair
  from public.remote_device_pairs
  where id = p_pair_id
  for update;

  select * into v_initiator
  from public.remote_device_enrollments
  where id = v_session.initiator_device_id
  for update;

  select * into v_target
  from public.remote_device_enrollments
  where id = v_session.target_device_id
  for update;

  perform 1 from public.universe_members
  where universe_id = v_session.universe_id
    and user_id = v_session.initiator_user_id
  for key share;
  v_initiator_member := found;

  perform 1 from public.universe_members
  where universe_id = v_session.universe_id
    and user_id = v_session.target_user_id
  for key share;
  v_target_member := found;

  if v_pair.id is null
     or v_pair.state <> 'active'
     or v_pair.universe_id <> v_session.universe_id
     or v_pair.active_transport_session_id is distinct from v_session.prior_transport_session_id
     or not (
       (v_pair.device_a_id = v_session.initiator_device_id and v_pair.device_b_id = v_session.target_device_id
        and v_pair.user_a_id = v_session.initiator_user_id and v_pair.user_b_id = v_session.target_user_id)
       or
       (v_pair.device_b_id = v_session.initiator_device_id and v_pair.device_a_id = v_session.target_device_id
        and v_pair.user_b_id = v_session.initiator_user_id and v_pair.user_a_id = v_session.target_user_id)
     )
     or v_initiator.id is null or v_target.id is null
     or v_initiator.user_id <> v_session.initiator_user_id
     or v_target.user_id <> v_session.target_user_id
     or v_initiator.universe_id <> v_session.universe_id
     or v_target.universe_id <> v_session.universe_id
     or v_initiator.state <> 'pending'
     or v_target.state <> 'pending'
     or not v_initiator_member
     or not v_target_member then
    update public.remote_device_transport_sessions
      set state = 'revoked', updated_at = now()
      where id = v_session.id;
    return false;
  end if;

  update public.remote_device_transport_sessions
    set state = 'active', activated_at = now(), updated_at = now()
    where id = v_session.id;

  update public.remote_device_pairs
    set active_transport_session_id = v_session.id
    where id = v_pair.id;

  return true;
end;
$$;

revoke all on function public.finalize_native_device_transport_rekey(uuid, uuid)
  from public, anon, authenticated;
grant execute on function public.finalize_native_device_transport_rekey(uuid, uuid)
  to service_role;

notify pgrst, 'reload schema';
commit;
