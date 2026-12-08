-- UniRide on Supabase: run this once in your project (Dashboard -> SQL Editor -> New query -> paste -> Run).
-- It is safe to run again: it drops and recreates UniRide's tables, so it also clears their data.
--
-- Tables (Table Editor): profiles, rides, requests, bookings, ratings, reports, blocks, messages, ride_locations.
-- Accounts themselves are under Authentication -> Users.

drop view if exists public.drivers;
drop table if exists public.ride_locations, public.messages, public.requests, public.blocks, public.reports, public.ratings, public.bookings, public.rides, public.profiles cascade;
drop function if exists public.handle_new_user() cascade;
drop function if exists public.book_seat(bigint);
drop function if exists public.cancel_booking(bigint);
drop function if exists public.accept_request(bigint, int);
drop function if exists public.on_ride(bigint);
drop function if exists public.can_share(bigint);
drop function if exists public.stamp_now() cascade;
drop function if exists public.now_ms();

-- ---------- tables ----------

-- One row per account (made automatically at sign-up), plus the three demo drivers.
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
  created_at  timestamptz not null default now(),
  check (seats_left between 0 and seats_total)
);

create table public.bookings (
  id         bigint generated always as identity primary key,
  ride_id    bigint not null references public.rides(id) on delete cascade,
  user_id    uuid not null references public.profiles(id) on delete cascade,
  created_ms bigint not null,
  status     text not null check (status in ('BOOKED', 'CANCELLED'))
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

-- What everyone may see of other users: their name and car (never email, phone or emergency contact).
create view public.drivers as
  select id, name, car_model, car_colour, car_plate from public.profiles;
grant select on public.drivers to anon, authenticated;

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

-- Returns 0 booked, 1 full, 2 already booked, 3 own ride, 4 not found, 5 driver blocked, 6 already left.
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
  if r.depart_ms <= public.now_ms() then return 6; end if;
  if exists (select 1 from public.bookings where ride_id = p_ride and user_id = me and status = 'BOOKED') then return 2; end if;
  if exists (select 1 from public.blocks where user_id = me and driver_id = r.driver_id) then return 5; end if;
  if r.seats_left <= 0 then return 1; end if;
  insert into public.bookings (ride_id, user_id, created_ms, status) values (p_ride, me, public.now_ms(), 'BOOKED');
  update public.rides set seats_left = seats_left - 1 where id = p_ride;
  return 0;
end $$;

-- Returns true when a booking was cancelled. A ride that has left cannot be cancelled.
create function public.cancel_booking(p_ride bigint) returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me  uuid := auth.uid();
  bid bigint;
begin
  if me is null then raise exception 'Log in first'; end if;
  perform 1 from public.rides where id = p_ride and depart_ms > public.now_ms() for update;
  if not found then return false; end if;
  select id into bid from public.bookings where ride_id = p_ride and user_id = me and status = 'BOOKED' limit 1;
  if bid is null then return false; end if;
  update public.bookings set status = 'CANCELLED' where id = bid;
  update public.rides set seats_left = seats_left + 1 where id = p_ride;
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

revoke execute on function public.book_seat(bigint), public.cancel_booking(bigint), public.accept_request(bigint, int) from public, anon;
grant execute on function public.book_seat(bigint), public.cancel_booking(bigint), public.accept_request(bigint, int) to authenticated;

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
  with check (driver_id = auth.uid() and seats_left = seats_total);

-- Bookings: your own, and the bookings on rides you drive. Made only through book_seat / cancel_booking.
create policy "bookings: mine or my rides" on public.bookings for select to authenticated
  using (user_id = auth.uid() or exists (select 1 from public.rides r where r.id = ride_id and r.driver_id = auth.uid()));

-- Ratings: everyone can read; only a rider who booked the ride can rate its driver.
create policy "ratings: read" on public.ratings for select to anon, authenticated using (true);
create policy "ratings: rate" on public.ratings for insert to authenticated
  with check (rater_id = auth.uid()
    and exists (select 1 from public.rides r where r.id = ride_id and r.driver_id = ratings.driver_id)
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

-- ---------- demo drivers and rides, so the Find tab is not empty on day one ----------

insert into public.profiles (id, email, name, car_model, car_colour, car_plate) values
  ('00000000-0000-0000-0000-00000000a001', 'aiman@demo.uniride',    'Aiman',    'Perodua Myvi', 'White',  'AKN 4821'),
  ('00000000-0000-0000-0000-00000000a002', 'meiling@demo.uniride',  'Mei Ling', 'Honda City',   'Silver', 'WVB 3307'),
  ('00000000-0000-0000-0000-00000000a003', 'karthik@demo.uniride',  'Karthik',  'Proton Saga',  'Red',    'PKA 1295');

-- Rate per seat = RM1.00 + km x RM0.60 / (seats + 1), rounded to 10 sen, as in the app.
insert into public.rides (driver_id, origin, dest, depart_ms, seats_total, seats_left, km, rate_cents, type, women_only)
select d::uuid, o, t, public.now_ms() + h * 3600000, s, s, km, (round(((100 + km * 60 / (s + 1)) / 10)::numeric) * 10)::int,
       case when km <= 30 then 'COMMUTE' else 'LONG' end, w
from (values
  ('00000000-0000-0000-0000-00000000a001', 'Westlake',             'UTAR Kampar Campus',   20, 3, 4.2,   false),
  ('00000000-0000-0000-0000-00000000a001', 'Taman Mahsuri Impian', 'UTAR Kampar Campus',   44, 3, 3.1,   false),
  ('00000000-0000-0000-0000-00000000a002', 'Unisuites',            'UTAR Kampar Campus',   22, 3, 2.4,   false),
  ('00000000-0000-0000-0000-00000000a002', 'UTAR Kampar Campus',   'Gopeng',               50, 3, 18.0,  false),
  ('00000000-0000-0000-0000-00000000a003', 'UTAR Kampar Campus',   'Tapah',                72, 3, 25.0,  false),
  ('00000000-0000-0000-0000-00000000a003', 'Meadow Park',          'UTAR Kampar Campus',   25, 2, 3.0,   false),
  ('00000000-0000-0000-0000-00000000a003', 'Champs Elysees',       'UTAR Kampar Campus',   28, 3, 2.6,   false),
  ('00000000-0000-0000-0000-00000000a002', 'Stanford',             'UTAR Kampar Campus',   47, 3, 2.2,   true),
  ('00000000-0000-0000-0000-00000000a001', 'UTAR Kampar Campus',   'Kampar Town',          96, 3, 5.0,   false)
) as v(d, o, t, h, s, km, w);

-- Demo reviews, so the demo drivers already have a score.
insert into public.ratings (ride_id, rater_id, driver_id, stars, tags, comment, created_ms)
select r.id, v.rater::uuid, r.driver_id, v.stars, v.tags, v.comment, public.now_ms() - v.days * 86400000
from (values
  ('Westlake',           '00000000-0000-0000-0000-00000000a002', 5, 'on_time,friendly',   'Picked me up right at the Westlake gate. Great music too!', 2),
  ('Westlake',           '00000000-0000-0000-0000-00000000a003', 4, 'safe',               'Careful driver, a few minutes late because of the rain.',   9),
  ('Unisuites',          '00000000-0000-0000-0000-00000000a001', 5, 'on_time,clean,safe', 'Super clean car and very punctual.',                        1),
  ('Unisuites',          '00000000-0000-0000-0000-00000000a003', 5, 'friendly,chat',      '',                                                          5),
  ('UTAR Kampar Campus', '00000000-0000-0000-0000-00000000a001', 4, 'smooth',             'Smooth drive to Tapah, dropped me right at my door.',       4),
  ('UTAR Kampar Campus', '00000000-0000-0000-0000-00000000a002', 4, 'on_time',            '',                                                          20)
) as v(origin, rater, stars, tags, comment, days)
join lateral (
  select id, driver_id from public.rides
  where origin = v.origin and (v.origin <> 'UTAR Kampar Campus' or dest = 'Tapah')
  order by id limit 1
) r on true;
