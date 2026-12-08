-- UniRide: trips around campus only (up to 30 km), and the new price per seat
-- = RM1.00 + road km x RM0.60 / (seats offered + 1), rounded to 10 sen.
-- For a project set up before this change. Run once in Supabase: SQL Editor -> New query -> paste -> Run.
-- (schema.sql already includes all of this.)

-- 1. The demo long trips become trips to nearby towns, so the demo drivers keep their reviews.
update public.rides set dest = 'Gopeng',      km = 18.0 where origin = 'UTAR Kampar Campus' and dest = 'Ipoh'                 and driver_id::text like '00000000-0000-0000-0000-00000000a00_';
update public.rides set dest = 'Tapah',       km = 25.0 where origin = 'UTAR Kampar Campus' and dest = 'Kuala Lumpur'         and driver_id::text like '00000000-0000-0000-0000-00000000a00_';
update public.rides set dest = 'Kampar Town', km = 5.0  where origin = 'UTAR Kampar Campus' and dest = 'Penang (George Town)' and driver_id::text like '00000000-0000-0000-0000-00000000a00_';
update public.ratings set comment = 'Smooth drive to Tapah, dropped me right at my door.'
 where comment = 'Smooth highway drive to KL, stopped once at R&R.';

-- 2. Any other ride or request over 30 km is removed (with its bookings, reviews and chat).
delete from public.rides    where km > 30;
delete from public.requests where km > 30;
update public.rides set type = 'COMMUTE';

-- 3. From now on the database refuses trips over 30 km.
alter table public.rides    drop constraint if exists rides_campus_km;
alter table public.rides    add  constraint rides_campus_km    check (km <= 30);
alter table public.requests drop constraint if exists requests_campus_km;
alter table public.requests add  constraint requests_campus_km check (km <= 30);

-- 4. The new price for every ride.
update public.rides set rate_cents = (round(((100 + km * 60 / (seats_total + 1)) / 10)::numeric) * 10)::int;

-- Accepting a request copies the passenger's pins onto the new ride.
create or replace function public.accept_request(p_request bigint, p_seats int) returns bigint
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

revoke execute on function public.accept_request(bigint, int) from public, anon;
grant execute on function public.accept_request(bigint, int) to authenticated;

notify pgrst, 'reload schema';
