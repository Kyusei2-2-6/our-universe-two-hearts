-- Make TURN credential rate limiting atomic under concurrent requests.
-- The advisory transaction lock serializes lease claims per device.
begin;

create or replace function public.claim_remote_device_ice_lease(
  p_pair_id uuid,
  p_device_id uuid,
  p_user_id uuid,
  p_expires_at timestamptz,
  p_max_requests integer default 10,
  p_window_seconds integer default 60
)
returns boolean
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  recent_count integer;
begin
  if p_max_requests < 1 or p_max_requests > 100
     or p_window_seconds < 1 or p_window_seconds > 3600 then
    raise exception 'Invalid TURN lease rate limit parameters';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(p_device_id::text, 0));

  select count(*)::integer into recent_count
  from public.remote_device_ice_leases
  where device_id = p_device_id
    and created_at > now() - make_interval(secs => p_window_seconds);

  if recent_count >= p_max_requests then
    return false;
  end if;

  insert into public.remote_device_ice_leases(pair_id, device_id, user_id, expires_at)
  values (p_pair_id, p_device_id, p_user_id, p_expires_at);

  return true;
end;
$$;

revoke all on function public.claim_remote_device_ice_lease(uuid, uuid, uuid, timestamptz, integer, integer)
  from public, anon, authenticated;
grant execute on function public.claim_remote_device_ice_lease(uuid, uuid, uuid, timestamptz, integer, integer)
  to service_role;

notify pgrst, 'reload schema';
commit;
