-- UniRide: places that students add, shared with everyone.
-- Run once in Supabase: SQL Editor -> New query -> paste -> Run. Safe to run again.
--
-- When a student posts a ride from or to a place that is not in the app's own list (a hostel, a shop, a
-- housing area) and has put the pin on the right building, the app saves the name and spot here, so every
-- other student's phone suggests it too. Everyone can read the list; only logged-in students can add, and
-- each student can change or remove only the places they added.

create table if not exists public.places (
  id         bigint generated always as identity primary key,
  name       text not null check (char_length(btrim(name)) between 2 and 80),
  lat        double precision not null check (lat between 3.5 and 5.5),      -- Perak and around
  lon        double precision not null check (lon between 100.3 and 102.0),
  added_by   uuid not null default auth.uid() references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now()
);

-- One row per name, whatever the capitals or spaces ("Kampar Hostel" = "kampar hostel ").
create unique index if not exists places_name_key on public.places (lower(btrim(name)));

alter table public.places enable row level security;

drop policy if exists "places: read" on public.places;
create policy "places: read" on public.places for select to anon, authenticated using (true);

drop policy if exists "places: add" on public.places;
create policy "places: add" on public.places for insert to authenticated with check (added_by = auth.uid());

drop policy if exists "places: fix own" on public.places;
create policy "places: fix own" on public.places for update to authenticated
  using (added_by = auth.uid()) with check (added_by = auth.uid());

drop policy if exists "places: remove own" on public.places;
create policy "places: remove own" on public.places for delete to authenticated using (added_by = auth.uid());

grant select on public.places to anon, authenticated;
grant insert, update, delete on public.places to authenticated;

-- Adds a place unless one with the same name is already there. Returns true when it was added.
-- At most 30 new places per student per day, so the list cannot be flooded.
create or replace function public.add_place(p_name text, p_lat double precision, p_lon double precision)
returns boolean language plpgsql security invoker set search_path = public as $$
declare
  me uuid := auth.uid();
  n int;
begin
  if me is null then raise exception 'Log in first'; end if;
  if (select count(*) from public.places where added_by = me and created_at > now() - interval '1 day') >= 30 then
    raise exception 'Too many places today';
  end if;
  insert into public.places (name, lat, lon, added_by)
  values (btrim(regexp_replace(p_name, '\s+', ' ', 'g')), p_lat, p_lon, me)
  on conflict ((lower(btrim(name)))) do nothing;
  get diagnostics n = row_count;
  return n > 0;
end $$;
revoke execute on function public.add_place(text, double precision, double precision) from public, anon;
grant execute on function public.add_place(text, double precision, double precision) to authenticated;

notify pgrst, 'reload schema';

-- What is there now.
select name, lat, lon, created_at from public.places order by created_at desc limit 20;
