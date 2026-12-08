-- No cancelling in the last 30 minutes before a ride leaves, by the driver or by a passenger.
-- Run this once in the Supabase SQL Editor of an existing UniRide project (after add_emergency_cancel.sql).
-- schema.sql already has it for a new project.

create or replace function public.cancel_booking(p_ride bigint, p_reason text default 'other') returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me  uuid := auth.uid();
  bid bigint;
begin
  if me is null then raise exception 'Log in first'; end if;
  -- Not in the last 30 minutes before the ride leaves (or after): the driver is counting on the seat.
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

create or replace function public.cancel_ride(p_ride bigint, p_reason text) returns boolean
language plpgsql security definer set search_path = public as $$
declare
  me uuid := auth.uid();
begin
  if me is null then raise exception 'Log in first'; end if;
  -- Not in the last 30 minutes before it leaves: the passengers are on their way.
  update public.rides set cancelled_ms = public.now_ms(),
         cancel_reason = case when p_reason in ('emergency', 'car_trouble', 'plans_changed', 'other') then p_reason else 'other' end
   where id = p_ride and driver_id = me and cancel_reason is null and depart_ms > public.now_ms() + 30 * 60000;
  if not found then return false; end if;
  delete from public.ride_locations where ride_id = p_ride;
  return true;
end $$;

revoke execute on function public.cancel_booking(bigint, text), public.cancel_ride(bigint, text) from public, anon;
grant execute on function public.cancel_booking(bigint, text), public.cancel_ride(bigint, text) to authenticated;

notify pgrst, 'reload schema';
