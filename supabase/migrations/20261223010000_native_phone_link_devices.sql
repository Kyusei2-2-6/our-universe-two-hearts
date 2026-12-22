-- Native Phone Link registry. Replaces the public Gist-backed URL directory
-- with per-Universe rows that can be read and updated by the two connected devices.

create table if not exists public.phone_link_devices (
  id uuid primary key default gen_random_uuid(),
  universe_id uuid not null references public.universes(id) on delete cascade,
  user_id uuid not null references public.profiles(id) on delete cascade,
  device_key text not null check (device_key in ('infinix', 'blackshark', 'other')),
  device_name text not null default 'Android',
  endpoint_url text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (universe_id, device_key)
);

create index if not exists idx_phone_link_devices_universe
  on public.phone_link_devices(universe_id);

alter table public.phone_link_devices enable row level security;

drop policy if exists phone_link_devices_select_member on public.phone_link_devices;
create policy phone_link_devices_select_member
  on public.phone_link_devices for select to authenticated
  using (public.is_universe_member(universe_id));

drop policy if exists phone_link_devices_insert_owner on public.phone_link_devices;
create policy phone_link_devices_insert_owner
  on public.phone_link_devices for insert to authenticated
  with check (
    user_id = auth.uid()
    and public.is_universe_member(universe_id)
  );

drop policy if exists phone_link_devices_update_owner on public.phone_link_devices;
create policy phone_link_devices_update_owner
  on public.phone_link_devices for update to authenticated
  using (user_id = auth.uid() and public.is_universe_member(universe_id))
  with check (user_id = auth.uid() and public.is_universe_member(universe_id));

drop policy if exists phone_link_devices_delete_owner on public.phone_link_devices;
create policy phone_link_devices_delete_owner
  on public.phone_link_devices for delete to authenticated
  using (user_id = auth.uid() and public.is_universe_member(universe_id));

grant select, insert, update, delete on public.phone_link_devices to authenticated;

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'phone_link_devices'
  ) then
    alter publication supabase_realtime add table public.phone_link_devices;
  end if;
end
$$;
