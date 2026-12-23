-- Deyandary native remote-access device registry.
-- Public keys only: never store private keys, access tokens, or shell credentials here.
-- A newly registered device is always pending until a separate authenticated
-- challenge-response pairing flow verifies possession of its Keystore private key.

begin;

create table if not exists public.remote_device_enrollments (
  id uuid primary key default gen_random_uuid(),
  universe_id uuid not null references public.universes(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_name text not null,
  platform text not null default 'android',
  public_key text not null,
  key_fingerprint text not null,
  state text not null default 'pending',
  created_at timestamptz not null default now(),
  last_seen_at timestamptz,
  revoked_at timestamptz,
  constraint remote_device_name_length check(char_length(trim(device_name)) between 1 and 100),
  constraint remote_device_platform_android check(platform = 'android'),
  constraint remote_device_public_key_length check(char_length(public_key) between 80 and 2000),
  constraint remote_device_fingerprint_format check(key_fingerprint ~ '^([0-9A-F]{2}:){31}[0-9A-F]{2}$'),
  constraint remote_device_state check(state in ('pending','revoked')),
  constraint remote_device_revocation_consistency check(
    (state = 'pending' and revoked_at is null)
    or (state = 'revoked' and revoked_at is not null)
  ),
  unique(user_id, key_fingerprint)
);

create index if not exists idx_remote_device_universe
  on public.remote_device_enrollments(universe_id, created_at desc);
create index if not exists idx_remote_device_user
  on public.remote_device_enrollments(user_id, created_at desc);

alter table public.remote_device_enrollments enable row level security;
alter table public.remote_device_enrollments replica identity full;

drop policy if exists "remote_device_select_universe_member" on public.remote_device_enrollments;
create policy "remote_device_select_universe_member"
on public.remote_device_enrollments
for select to authenticated
using(public.is_universe_member(universe_id));

drop policy if exists "remote_device_insert_self_member" on public.remote_device_enrollments;
create policy "remote_device_insert_self_member"
on public.remote_device_enrollments
for insert to authenticated
with check(
  user_id = auth.uid()
  and state = 'pending'
  and revoked_at is null
  and public.is_universe_member(universe_id)
);

drop policy if exists "remote_device_update_self_member" on public.remote_device_enrollments;
create policy "remote_device_update_self_member"
on public.remote_device_enrollments
for update to authenticated
using(user_id = auth.uid() and public.is_universe_member(universe_id))
with check(
  user_id = auth.uid()
  and public.is_universe_member(universe_id)
  and (
    (state = 'pending' and revoked_at is null)
    or (state = 'revoked' and revoked_at is not null)
  )
);

drop policy if exists "remote_device_delete_self_member" on public.remote_device_enrollments;
create policy "remote_device_delete_self_member"
on public.remote_device_enrollments
for delete to authenticated
using(user_id = auth.uid() and public.is_universe_member(universe_id));

revoke all on public.remote_device_enrollments from anon, authenticated;
grant select, insert, update, delete on public.remote_device_enrollments to authenticated;

do $$
begin
  if not exists(
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'remote_device_enrollments'
  ) then
    alter publication supabase_realtime add table public.remote_device_enrollments;
  end if;
end $$;

notify pgrst, 'reload schema';

commit;
