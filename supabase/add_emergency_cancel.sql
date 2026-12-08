-- UniRide: drivers and passengers can cancel with a reason (for example an emergency),
-- and everyone's number of shared trips for the level badge (Bronze, Silver, Gold, Platinum).
-- For a project set up before this change. Run once in Supabase: SQL Editor -> New query -> paste -> Run.
-- It is safe to run again. (schema.sql already includes all of this.)
--
--   * A driver cancels the whole ride (cancel_ride). It leaves Find, and every passenger booked on it
--     sees "Cancelled by the driver" with the reason in My trips and in the bell.
--   * A passenger cancels their seat (cancel_booking) and can say why; the driver sees it in the bell.
-- Reasons are saved as keys: emergency, car_trouble, plans_changed, other.

-- 1. Where the reason and the time of cancelling are kept.
alter table public.rides    add column if not exists cancel_reason text;
alter table public.rides    add column if not exists cancelled_ms  bigint;
alter table public.bookings add column if not exists cancel_reason text;
alter table public.bookings add column if not exists cancelled_ms  bigint;
alter table public.rides    drop constraint if exists rides_cancel_reason;
alter table public.rides    add  constraint rides_cancel_reason
  check (cancel_reason is null or cancel_reason in ('emergency', 'car_trouble', 'plans_changed', 'other'));
alter table public.bookings drop constraint if exists bookings_cancel_reason;
alter table public.bookings add  constraint bookings_cancel_reason
  check (cancel_reason is null or cancel_reason in ('emergency', 'car_trouble', 'plans_changed', 'other'));

-- 2. A new ride cannot be posted as already cancelled.
drop policy if exists "rides: post" on public.rides;
create policy "rides: post" on public.rides for insert to authenticated
  with check (driver_id = auth.uid() and seats_left = seats_total and cancel_reason is null);

-- 3. A cancelled ride cannot be booked (7 = cancelled by the driver).
create or replace function public.book_seat(p_ride bigint) returns int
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

-- 4. A passenger cancels their seat, with a reason. Older app versions call it without one.
drop function if exists public.cancel_booking(bigint);
create or replace function public.cancel_booking(p_ride bigint, p_reason text default 'other') returns boolean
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
  update public.bookings set status = 'CANCELLED', cancelled_ms = public.now_ms(),
         cancel_reason = case when p_reason in ('emergency', 'car_trouble', 'plans_changed', 'other') then p_reason else 'other' end
   where id = bid;
  update public.rides set seats_left = seats_left + 1 where id = p_ride;
  return true;
end $$;

-- 5. The driver cancels the whole ride, before it leaves. The passengers' bookings stay, so they see it.
create or replace function public.cancel_ride(p_ride bigint, p_reason text) returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid();
begin
  if me is null then raise exception 'Log in first'; end if;
  update public.rides set cancelled_ms = public.now_ms(),
         cancel_reason = case when p_reason in ('emergency', 'car_trouble', 'plans_changed', 'other') then p_reason else 'other' end
   where id = p_ride and driver_id = me and cancel_reason is null and depart_ms > public.now_ms();
  if not found then return false; end if;
  -- Nobody shares a live location for a ride that is not happening.
  delete from public.ride_locations where ride_id = p_ride;
  return true;
end $$;

revoke execute on function public.book_seat(bigint), public.cancel_booking(bigint, text), public.cancel_ride(bigint, text) from public, anon;
grant execute on function public.book_seat(bigint), public.cancel_booking(bigint, text), public.cancel_ride(bigint, text) to authenticated;

-- 6. A cancelled ride cannot be rated, and its driver cannot share a live location.
drop policy if exists "ratings: rate" on public.ratings;
create policy "ratings: rate" on public.ratings for insert to authenticated
  with check (rater_id = auth.uid()
    and exists (select 1 from public.rides r where r.id = ride_id and r.driver_id = ratings.driver_id and r.cancel_reason is null)
    and exists (select 1 from public.bookings b where b.ride_id = ratings.ride_id and b.user_id = auth.uid() and b.status = 'BOOKED'));

create or replace function public.can_share(p_ride bigint) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.rides where id = p_ride and driver_id = auth.uid() and cancel_reason is null
                 and public.now_ms() between depart_ms - 30 * 60000 and depart_ms + 4 * 3600000)
$$;

-- 7. Everyone's shared trips, for the level badge beside their name.
create or replace view public.drivers as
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

notify pgrst, 'reload schema';
