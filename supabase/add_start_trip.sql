-- "Start trip": the driver confirms the passengers are in the car, and everyone's map switches from the
-- pick-up point to the whole route. Run this once in the Supabase SQL Editor of an existing UniRide project.
-- schema.sql already has it for a new project.

alter table public.rides add column if not exists started_ms bigint;

-- The driver starts the trip, from 30 minutes before the ride leaves until 4 hours after.
-- False when it is not their ride, it was cancelled, it already started, or it is not that time.
create or replace function public.start_trip(p_ride bigint) returns boolean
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

revoke execute on function public.start_trip(bigint) from public, anon;
grant execute on function public.start_trip(bigint) to authenticated;

notify pgrst, 'reload schema';
