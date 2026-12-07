-- Chat and the driver's live location. Run this once in an existing UniRide project
-- (Dashboard -> SQL Editor -> New query -> paste -> Run). It keeps all existing data and is safe to run again.
-- A new project gets the same from schema.sql.

-- Messages in a ride's chat. Only the driver and the riders booked on the ride can read or send them.
create table if not exists public.messages (
  id         bigint generated always as identity primary key,
  ride_id    bigint not null references public.rides(id) on delete cascade,
  sender_id  uuid not null references public.profiles(id) on delete cascade,
  body       text not null check (char_length(btrim(body)) between 1 and 500),
  created_ms bigint not null default 0
);
create index if not exists messages_ride on public.messages(ride_id, id);

-- Where the driver is right now, one row per ride while the driver shares it.
create table if not exists public.ride_locations (
  ride_id    bigint primary key references public.rides(id) on delete cascade,
  lat        double precision not null check (lat between -90 and 90),
  lon        double precision not null check (lon between -180 and 180),
  updated_ms bigint not null default 0
);

-- The database's clock sets the times, so a phone with a wrong clock cannot change the order of messages.
create or replace function public.stamp_now() returns trigger
language plpgsql set search_path = public as $$
begin
  if tg_table_name = 'messages' then new.created_ms := public.now_ms();
  else new.updated_ms := public.now_ms(); end if;
  return new;
end $$;

drop trigger if exists messages_stamp on public.messages;
create trigger messages_stamp before insert on public.messages
  for each row execute function public.stamp_now();
drop trigger if exists ride_locations_stamp on public.ride_locations;
create trigger ride_locations_stamp before insert or update on public.ride_locations
  for each row execute function public.stamp_now();

-- True when the logged-in user drives this ride or has a seat booked on it.
create or replace function public.on_ride(p_ride bigint) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.rides where id = p_ride and driver_id = auth.uid())
      or exists (select 1 from public.bookings where ride_id = p_ride and user_id = auth.uid() and status = 'BOOKED')
$$;

-- True when the logged-in user drives this ride and it is time to share: from 30 minutes before it leaves
-- until 4 hours after.
create or replace function public.can_share(p_ride bigint) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.rides where id = p_ride and driver_id = auth.uid()
                 and public.now_ms() between depart_ms - 30 * 60000 and depart_ms + 4 * 3600000)
$$;

revoke execute on function public.on_ride(bigint), public.can_share(bigint) from public, anon;
grant execute on function public.on_ride(bigint), public.can_share(bigint) to authenticated;

grant select, insert on public.messages to authenticated;
grant select, insert, update, delete on public.ride_locations to authenticated;
grant usage, select on all sequences in schema public to authenticated;

alter table public.messages       enable row level security;
alter table public.ride_locations enable row level security;

drop policy if exists "messages: on the ride" on public.messages;
drop policy if exists "messages: send"        on public.messages;
create policy "messages: on the ride" on public.messages for select to authenticated using (public.on_ride(ride_id));
create policy "messages: send"        on public.messages for insert to authenticated
  with check (sender_id = auth.uid() and public.on_ride(ride_id));

drop policy if exists "location: on the ride"  on public.ride_locations;
drop policy if exists "location: driver adds"  on public.ride_locations;
drop policy if exists "location: driver moves" on public.ride_locations;
drop policy if exists "location: driver stops" on public.ride_locations;
create policy "location: on the ride"  on public.ride_locations for select to authenticated using (public.on_ride(ride_id));
create policy "location: driver adds"  on public.ride_locations for insert to authenticated with check (public.can_share(ride_id));
create policy "location: driver moves" on public.ride_locations for update to authenticated
  using (public.can_share(ride_id)) with check (public.can_share(ride_id));
create policy "location: driver stops" on public.ride_locations for delete to authenticated
  using (exists (select 1 from public.rides r where r.id = ride_id and r.driver_id = auth.uid()));
