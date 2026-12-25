-- Atomically validate and finalize a native device pairing.
-- Lock the session and both device enrollments so revocation or membership
-- changes cannot race the final authorization check and pair write.

begin;

create or replace function public.finalize_native_device_pairing(p_session_id uuid)
returns boolean
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_session public.remote_device_pairing_sessions%rowtype;
  v_initiator public.remote_device_enrollments%rowtype;
  v_target public.remote_device_enrollments%rowtype;
  v_pair_first boolean;
  v_initiator_member boolean;
  v_target_member boolean;
begin
  if coalesce(auth.role(), '') <> 'service_role' then
    raise exception 'service role required';
  end if;

  select * into v_session
  from public.remote_device_pairing_sessions
  where id = p_session_id
  for update;

  if not found then
    raise exception 'pairing session not found';
  end if;

  if v_session.state = 'paired' then
    return true;
  end if;

  if v_session.state <> 'awaiting_proofs'
     or v_session.initiator_signature is null
     or v_session.target_signature is null then
    return false;
  end if;

  if v_session.expires_at <= now() then
    update public.remote_device_pairing_sessions
      set state = 'expired', updated_at = now()
      where id = v_session.id;
    return false;
  end if;

  select * into v_initiator
  from public.remote_device_enrollments
  where id = v_session.initiator_device_id
  for update;

  select * into v_target
  from public.remote_device_enrollments
  where id = v_session.target_device_id
  for update;

  -- Lock membership rows too: a concurrent leave/remove operation must
  -- finish before this transaction decides whether both users are members.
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

  if v_initiator.id is null or v_target.id is null
     or v_initiator.user_id <> v_session.initiator_user_id
     or v_target.user_id <> v_session.target_user_id
     or v_initiator.universe_id <> v_session.universe_id
     or v_target.universe_id <> v_session.universe_id
     or v_initiator.state <> 'pending'
     or v_target.state <> 'pending'
     or not v_initiator_member
     or not v_target_member then
    update public.remote_device_pairing_sessions
      set state = 'revoked', updated_at = now()
      where id = v_session.id;
    return false;
  end if;

  v_pair_first := v_session.initiator_device_id < v_session.target_device_id;

  insert into public.remote_device_pairs (
    universe_id, device_a_id, device_b_id, user_a_id, user_b_id,
    session_id, state, paired_at, revoked_at
  ) values (
    v_session.universe_id,
    case when v_pair_first then v_session.initiator_device_id else v_session.target_device_id end,
    case when v_pair_first then v_session.target_device_id else v_session.initiator_device_id end,
    case when v_pair_first then v_session.initiator_user_id else v_session.target_user_id end,
    case when v_pair_first then v_session.target_user_id else v_session.initiator_user_id end,
    v_session.id, 'active', now(), null
  )
  on conflict (device_a_id, device_b_id) do update set
    universe_id = excluded.universe_id,
    user_a_id = excluded.user_a_id,
    user_b_id = excluded.user_b_id,
    session_id = excluded.session_id,
    state = 'active',
    paired_at = excluded.paired_at,
    revoked_at = null;

  update public.remote_device_pairing_sessions
    set state = 'paired', paired_at = now(), updated_at = now()
    where id = v_session.id;

  return true;
end;
$$;

revoke all on function public.finalize_native_device_pairing(uuid) from public, anon, authenticated;
grant execute on function public.finalize_native_device_pairing(uuid) to service_role;

commit;
