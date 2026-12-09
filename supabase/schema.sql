-- UniRide on Supabase: run this once in your project (Dashboard -> SQL Editor -> New query -> paste -> Run).
-- It is safe to run again: it drops and recreates UniRide's tables, so it also clears their data.
--
-- Tables (Table Editor): profiles, rides, requests, bookings, ratings, reports, blocks, messages, ride_locations, places,
-- push_tokens.
-- Accounts themselves are under Authentication -> Users.

drop view if exists public.drivers;
drop table if exists public.push_tokens, public.places, public.ride_locations, public.messages, public.requests, public.blocks, public.reports, public.ratings, public.bookings, public.rides, public.profiles cascade;
drop function if exists public.handle_new_user() cascade;
drop function if exists public.book_seat(bigint);
drop function if exists public.cancel_booking(bigint);
drop function if exists public.cancel_booking(bigint, text);
drop function if exists public.cancel_ride(bigint, text);
drop function if exists public.start_trip(bigint);
drop function if exists public.end_trip(bigint);
drop function if exists public.accept_request(bigint, int);
drop function if exists public.on_ride(bigint);
drop function if exists public.can_share(bigint);
drop function if exists public.stamp_now() cascade;
drop function if exists public.now_ms();
drop function if exists public.delete_my_account();
drop function if exists public.save_push_token(text);
drop function if exists public.drop_push_token(text);

-- ---------- tables ----------

-- One row per account (made automatically at sign-up).
create table public.profiles (
  id         uuid primary key,
  email      text not null unique,
  name       text not null,
  phone      text not null default '',
  em_name    text not null default '',   -- emergency contact
  em_phone   text not null default '',
  car_model  text not null default '',
  car_colour text not null default '',
  car_plate  text not null default '',
  created_at timestamptz not null default now()
);

create table public.rides (
  id          bigint generated always as identity primary key,
  driver_id   uuid not null references public.profiles(id) on delete cascade,
  origin      text not null,
  dest        text not null,
  depart_ms   bigint not null,               -- departure time, milliseconds since 1970 (UTC)
  seats_total int not null check (seats_total between 1 and 6),
  seats_left  int not null,
  km          double precision not null check (km > 0 and km <= 30),
  rate_cents  int not null check (rate_cents >= 0),
  type        text not null check (type in ('COMMUTE', 'LONG')),
  women_only  boolean not null default false,
  o_lat double precision, o_lon double precision,   -- exact pick-up spot dragged on the map (optional)
  d_lat double precision, d_lon double precision,   -- exact drop-off spot (optional)
  cancel_reason text check (cancel_reason in ('emergency', 'car_trouble', 'plans_changed', 'other')),  -- set when the driver cancels
  cancelled_ms  bigint,
  started_ms    bigint,                    -- when the driver confirmed the passengers were picked up (Start trip)
  ended_ms      bigint,                    -- when the driver ended the trip (End trip): the ride is completed
  created_at  timestamptz not null default now(),
  check (seats_left between 0 and seats_total)
);

create table public.bookings (
  id         bigint generated always as identity primary key,
  ride_id    bigint not null references public.rides(id) on delete cascade,
  user_id    uuid not null references public.profiles(id) on delete cascade,
  created_ms bigint not null,
  status     text not null check (status in ('BOOKED', 'CANCELLED')),
  cancel_reason text check (cancel_reason in ('emergency', 'car_trouble', 'plans_changed', 'other')),  -- why the passenger cancelled
  cancelled_ms  bigint
);
create index on public.bookings(ride_id);
create index on public.bookings(user_id);

create table public.ratings (
  id         bigint generated always as identity primary key,
  ride_id    bigint not null references public.rides(id) on delete cascade,
  rater_id   uuid not null references public.profiles(id) on delete cascade,
  driver_id  uuid not null references public.profiles(id) on delete cascade,
  stars      int not null check (stars between 1 and 5),
  tags       text not null default '',       -- e.g. 'on_time,safe'
  comment    text not null default '' check (char_length(comment) <= 200),
  created_ms bigint not null,
  unique (ride_id, rater_id)
);

create table public.reports (
  id          bigint generated always as identity primary key,
  ride_id     bigint not null references public.rides(id) on delete cascade,
  reporter_id uuid not null references public.profiles(id) on delete cascade,
  driver_id   uuid not null references public.profiles(id) on delete cascade,
  reason      text not null,
  created_ms  bigint not null,
  unique (ride_id, reporter_id)
);

create table public.blocks (
  user_id   uuid not null references public.profiles(id) on delete cascade,
  driver_id uuid not null references public.profiles(id) on delete cascade,
  primary key (user_id, driver_id)
);

-- A passenger asking for a ride ("I need a ride from Westlake to campus tomorrow at 8").
-- A driver who accepts it gets a ride with the passenger already booked (accept_request).
create table public.requests (
  id         bigint generated always as identity primary key,
  rider_id   uuid not null references public.profiles(id) on delete cascade,
  origin     text not null,
  dest       text not null,
  depart_ms  bigint not null,
  km         double precision not null check (km > 0 and km <= 30),
  status     text not null default 'OPEN' check (status in ('OPEN', 'ACCEPTED', 'CANCELLED')),
  ride_id    bigint references public.rides(id) on delete set null,
  created_ms bigint not null,
  o_lat double precision, o_lon double precision,   -- exact pick-up spot dragged on the map (optional)
  d_lat double precision, d_lon double precision    -- exact drop-off spot (optional)
);
create index on public.requests(status, depart_ms);

-- What everyone may see of other users (name, car and trip count, never email, phone or emergency
-- contact) is the view public.drivers, made below once the trip counting functions exist.

-- ---------- sign-up ----------

-- Only UTAR emails may register, and each new account gets its profiles row.
create function public.handle_new_user() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if lower(new.email) not like '%@1utar.my' and lower(new.email) not like '%@utar.edu.my' then
    raise exception 'Use your UTAR email (@1utar.my or @utar.edu.my)';
  end if;
  insert into public.profiles (id, email, name)
  values (new.id, lower(new.email), coalesce(nullif(trim(new.raw_user_meta_data ->> 'name'), ''), split_part(new.email, '@', 1)));
  return new;
end $$;

create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- ---------- booking and cancelling (one place, so two riders cannot take the last seat) ----------

create function public.now_ms() returns bigint language sql stable as $$
  select (extract(epoch from now()) * 1000)::bigint
$$;

-- Returns 0 booked, 1 full, 2 already booked, 3 own ride, 4 not found, 5 driver blocked, 6 already left,
-- 7 cancelled by the driver.
create function public.book_seat(p_ride bigint) returns int
language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid();
  r  public.rides;
begin
  if me is null then raise exception 'Log in first'; end if;
  select * into r from public.rides where id = p_ride for update;
  if not found then return 4; end if;
  if r.driver_id = me then return 3; end if;
  if r.cancel_reason is not null then return 7; end if;
  if r.depart_ms <= public.now_ms() then return 6; end if;
  if exists (select 1 from public.bookings where ride_id = p_ride and user_id = me and status = 'BOOKED') then return 2; end if;
  if exists (select 1 from public.blocks where user_id = me and driver_id = r.driver_id) then return 5; end if;
  if r.seats_left <= 0 then return 1; end if;
  insert into public.bookings (ride_id, user_id, created_ms, status) values (p_ride, me, public.now_ms(), 'BOOKED');
  update public.rides set seats_left = seats_left - 1 where id = p_ride;
  return 0;
end $$;

-- Returns true when a booking was cancelled. Not in the last 30 minutes before the ride leaves, or after.
-- The passenger says why: emergency, car_trouble, plans_changed or other.
create function public.cancel_booking(p_ride bigint, p_reason text default 'other') returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me  uuid := auth.uid();
  bid bigint;
begin
  if me is null then raise exception 'Log in first'; end if;
  perform 1 from public.rides where id = p_ride and depart_ms > public.now_ms() + 30 * 60000 for update;
  if not found then return false; end if;
  select id into bid from public.bookings where ride_id = p_ride and user_id = me and status = 'BOOKED' limit 1;
  if bid is null then return false; end if;
  update public.bookings set status = 'CANCELLED', cancelled_ms = public.now_ms(),
         cancel_reason = case when p_reason in ('emergency', 'car_trouble', 'plans_changed', 'other') then p_reason else 'other' end
   where id = bid;
  update public.rides set seats_left = seats_left + 1 where id = p_ride;
  return true;
end $$;

-- The driver cancels the whole ride, up to 30 minutes before it leaves (for example an emergency). The passengers'
-- bookings stay, so they see "Cancelled by the driver" and the reason.
create function public.cancel_ride(p_ride bigint, p_reason text) returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid();
begin
  if me is null then raise exception 'Log in first'; end if;
  update public.rides set cancelled_ms = public.now_ms(),
         cancel_reason = case when p_reason in ('emergency', 'car_trouble', 'plans_changed', 'other') then p_reason else 'other' end
   where id = p_ride and driver_id = me and cancel_reason is null and depart_ms > public.now_ms() + 30 * 60000;
  if not found then return false; end if;
  delete from public.ride_locations where ride_id = p_ride;
  return true;
end $$;

-- The driver starts the trip once the passengers are in the car, from 30 minutes before the ride leaves
-- until 4 hours after. False when it is not their ride, it was cancelled, it already started, or not that time.
create function public.start_trip(p_ride bigint) returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid();
begin
  if me is null then raise exception 'Log in first'; end if;
  update public.rides set started_ms = public.now_ms()
   where id = p_ride and driver_id = me and cancel_reason is null and started_ms is null
     and public.now_ms() between depart_ms - 30 * 60000 and depart_ms + 4 * 3600000;
  return found;
end $$;

-- Once everyone has arrived, the driver ends the trip they started; their live location is taken off.
-- False when it is not their ride, it was cancelled, it has not started, or it already ended.
create function public.end_trip(p_ride bigint) returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid();
begin
  if me is null then raise exception 'Log in first'; end if;
  update public.rides set ended_ms = public.now_ms()
   where id = p_ride and driver_id = me and cancel_reason is null and started_ms is not null and ended_ms is null;
  if not found then return false; end if;
  delete from public.ride_locations where ride_id = p_ride;
  return true;
end $$;

-- A driver accepts a request: makes a ride with p_seats seats and books the passenger into one.
-- Returns the new ride id, or -1 taken or cancelled, -2 own request, -3 already left.
create function public.accept_request(p_request bigint, p_seats int) returns bigint
language plpgsql security definer set search_path = public as $$
declare
  me  uuid := auth.uid();
  q   public.requests;
  rid bigint;
  n   int := least(greatest(p_seats, 1), 6);
begin
  if me is null then raise exception 'Log in first'; end if;
  select * into q from public.requests where id = p_request for update;
  if not found or q.status <> 'OPEN' then return -1; end if;
  if q.rider_id = me then return -2; end if;
  if q.depart_ms <= public.now_ms() then return -3; end if;
  -- A passenger who blocked this driver never gets them.
  if exists (select 1 from public.blocks where user_id = q.rider_id and driver_id = me) then return -1; end if;
  insert into public.rides (driver_id, origin, dest, depart_ms, seats_total, seats_left, km, rate_cents, type,
                            o_lat, o_lon, d_lat, d_lon)
  values (me, q.origin, q.dest, q.depart_ms, n, n - 1, q.km, (round(((100 + q.km * 60 / (n + 1)) / 10)::numeric) * 10)::int,
          case when q.km <= 30 then 'COMMUTE' else 'LONG' end, q.o_lat, q.o_lon, q.d_lat, q.d_lon)
  returning id into rid;
  insert into public.bookings (ride_id, user_id, created_ms, status) values (rid, q.rider_id, public.now_ms(), 'BOOKED');
  update public.requests set status = 'ACCEPTED', ride_id = rid where id = p_request;
  return rid;
end $$;

revoke execute on function public.book_seat(bigint), public.cancel_booking(bigint, text), public.cancel_ride(bigint, text), public.start_trip(bigint), public.end_trip(bigint), public.accept_request(bigint, int) from public, anon;
grant execute on function public.book_seat(bigint), public.cancel_booking(bigint, text), public.cancel_ride(bigint, text), public.start_trip(bigint), public.end_trip(bigint), public.accept_request(bigint, int) to authenticated;

-- Driver names and cars for everyone (no emails or phones), with their shared trips for the level badge.
create view public.drivers as
  select p.id, p.name, p.car_model, p.car_colour, p.car_plate,
         -- Shared trips, for the level badge (Bronze, Silver 5, Gold 15, Platinum 30): rides they took and rides
         -- they drove with at least one passenger, once the ride has left and was not cancelled.
         ((select count(*) from public.rides r
            where r.driver_id = p.id and r.cancel_reason is null and r.depart_ms < public.now_ms()
              and exists (select 1 from public.bookings b where b.ride_id = r.id and b.status = 'BOOKED'))
        + (select count(*) from public.bookings b join public.rides r on r.id = b.ride_id
            where b.user_id = p.id and b.status = 'BOOKED' and r.cancel_reason is null and r.depart_ms < public.now_ms()))::int as trips
    from public.profiles p;
grant select on public.drivers to anon, authenticated;

-- A user can delete their own account; everything they made goes with it (on delete cascade).
create function public.delete_my_account() returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid();
begin
  if me is null then raise exception 'Log in first'; end if;
  delete from public.profiles where id = me;
  delete from auth.users where id = me;
  return true;
end $$;
revoke execute on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated;

-- ---------- table access for the app (row level security below narrows it to the right rows) ----------

grant usage on schema public to anon, authenticated;
grant select on public.rides, public.ratings to anon;
grant select on public.profiles, public.rides, public.requests, public.bookings, public.ratings,
                public.reports, public.blocks to authenticated;
grant insert on public.rides, public.requests, public.ratings, public.reports, public.blocks to authenticated;
grant update on public.profiles, public.requests, public.ratings, public.reports to authenticated;
grant delete on public.blocks to authenticated;
grant usage, select on all sequences in schema public to authenticated;

-- ---------- who may read and change what (row level security) ----------

alter table public.profiles enable row level security;
alter table public.rides    enable row level security;
alter table public.bookings enable row level security;
alter table public.ratings  enable row level security;
alter table public.reports  enable row level security;
alter table public.blocks   enable row level security;
alter table public.requests enable row level security;

-- Your own profile: read and edit it (other people only see public.drivers).
create policy "own profile: read"   on public.profiles for select to authenticated using (id = auth.uid());
create policy "own profile: update" on public.profiles for update to authenticated using (id = auth.uid()) with check (id = auth.uid());

-- Rides: everyone (guests too) can browse; you post rides as yourself. Seats change only through book_seat.
create policy "rides: browse" on public.rides for select to anon, authenticated using (true);
create policy "rides: post"   on public.rides for insert to authenticated
  with check (driver_id = auth.uid() and seats_left = seats_total and cancel_reason is null);

-- Bookings: your own, and the bookings on rides you drive. Made only through book_seat / cancel_booking.
create policy "bookings: mine or my rides" on public.bookings for select to authenticated
  using (user_id = auth.uid() or exists (select 1 from public.rides r where r.id = ride_id and r.driver_id = auth.uid()));

-- Ratings: everyone can read; only a rider who booked the ride can rate its driver.
create policy "ratings: read" on public.ratings for select to anon, authenticated using (true);
create policy "ratings: rate" on public.ratings for insert to authenticated
  with check (rater_id = auth.uid()
    and exists (select 1 from public.rides r where r.id = ride_id and r.driver_id = ratings.driver_id and r.cancel_reason is null)
    and exists (select 1 from public.bookings b where b.ride_id = ratings.ride_id and b.user_id = auth.uid() and b.status = 'BOOKED'));
create policy "ratings: change mine" on public.ratings for update to authenticated
  using (rater_id = auth.uid()) with check (rater_id = auth.uid());

-- Reports: send and see your own (the team reads all of them in the dashboard).
create policy "reports: mine"   on public.reports for select to authenticated using (reporter_id = auth.uid());
create policy "reports: send"   on public.reports for insert to authenticated with check (reporter_id = auth.uid());
create policy "reports: change" on public.reports for update to authenticated using (reporter_id = auth.uid()) with check (reporter_id = auth.uid());

-- Requests: drivers see open ones, you see your own; you post and cancel your own. Accepting is accept_request.
create policy "requests: open or mine" on public.requests for select to authenticated
  using (status = 'OPEN' or rider_id = auth.uid());
create policy "requests: post"   on public.requests for insert to authenticated
  with check (rider_id = auth.uid() and status = 'OPEN' and ride_id is null);
create policy "requests: cancel" on public.requests for update to authenticated
  using (rider_id = auth.uid() and status = 'OPEN') with check (rider_id = auth.uid() and status = 'CANCELLED');

-- Blocked drivers: only your own list.
create policy "blocks: mine"    on public.blocks for select to authenticated using (user_id = auth.uid());
create policy "blocks: add"     on public.blocks for insert to authenticated with check (user_id = auth.uid());
create policy "blocks: remove"  on public.blocks for delete to authenticated using (user_id = auth.uid());

-- ---------- chat and the driver's live location (same as add_chat_and_location.sql) ----------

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
  select exists (select 1 from public.rides where id = p_ride and driver_id = auth.uid() and cancel_reason is null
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

-- ---------- places students add (supabase/add_shared_places.sql) ----------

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

-- ---------- push messages (sent by supabase/functions/notify-change) ----------

-- Each phone's push address (from Firebase) and who is logged in on it. Only the notify-change function
-- reads this table; the app saves and removes its own address with the two functions below.
create table if not exists public.push_tokens (
  token      text primary key,
  user_id    uuid not null references public.profiles(id) on delete cascade,
  updated_at timestamptz not null default now()
);
create index if not exists push_tokens_user on public.push_tokens(user_id);
alter table public.push_tokens enable row level security;
revoke all on public.push_tokens from anon, authenticated;

-- Saves this phone's address for the logged-in user (a phone belongs to whoever logged in last).
create or replace function public.save_push_token(p_token text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'Log in first'; end if;
  if length(p_token) not between 20 and 4096 then raise exception 'Bad token'; end if;
  insert into public.push_tokens (token, user_id) values (p_token, auth.uid())
  on conflict (token) do update set user_id = excluded.user_id, updated_at = now();
end $$;

-- Stops pushes to this phone when its user logs out.
create or replace function public.drop_push_token(p_token text) returns void
language sql security definer set search_path = public as $$
  delete from public.push_tokens where token = p_token and user_id = auth.uid();
$$;

revoke execute on function public.save_push_token(text), public.drop_push_token(text) from public, anon;
grant execute on function public.save_push_token(text), public.drop_push_token(text) to authenticated;
