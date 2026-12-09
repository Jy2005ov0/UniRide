-- "End trip": once everyone has arrived, the driver ends the trip. The ride shows as completed for the driver
-- and the passengers, the driver's live location is taken off, and the passengers are asked to rate the driver.
-- Run this once in the Supabase SQL Editor of an existing UniRide project (needs add_start_trip.sql first).
-- schema.sql already has it for a new project. It is safe to run again.

alter table public.rides add column if not exists ended_ms bigint;

-- The driver ends a trip they started. False when it is not their ride, it was cancelled, it has not started,
-- or it already ended.
create or replace function public.end_trip(p_ride bigint) returns boolean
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

revoke execute on function public.end_trip(bigint) from public, anon;
grant execute on function public.end_trip(bigint) to authenticated;

notify pgrst, 'reload schema';
