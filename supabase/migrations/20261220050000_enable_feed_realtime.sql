-- Enable database change events consumed by the native Deyandary feed.
-- Run once in the Supabase SQL Editor for this project.
-- This is additive and does not alter existing rows or RLS policies.

do $$
declare
  table_name text;
begin
  if not exists (
    select 1 from pg_publication where pubname = 'supabase_realtime'
  ) then
    raise exception 'Publication supabase_realtime was not found. Enable Supabase Realtime for this project first.';
  end if;

  foreach table_name in array array['entries', 'comments', 'reactions', 'attachments']
  loop
    if not exists (
      select 1
      from pg_publication_tables
      where pubname = 'supabase_realtime'
        and schemaname = 'public'
        and tablename = table_name
    ) then
      execute format(
        'alter publication supabase_realtime add table public.%I',
        table_name
      );
    end if;
  end loop;
end
$$;
