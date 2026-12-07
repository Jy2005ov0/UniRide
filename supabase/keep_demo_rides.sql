-- UniRide: keep the demo rides (Aiman, Mei Ling, Karthik) in the future.
-- Run once in Supabase: SQL Editor -> New query -> paste -> Run.
-- Every hour, a demo ride that has left and that nobody is booked on moves forward by whole weeks,
-- so it keeps the same day and time and Find never runs out of rides. Real users' rides are never touched.

create extension if not exists pg_cron;

create or replace function public.roll_demo_rides() returns void
language sql security definer set search_path = public as $$
  update public.rides r
     set depart_ms = r.depart_ms + 604800000 * ceil((public.now_ms() - r.depart_ms) / 604800000.0 + 0.0001)::bigint,
         seats_left = r.seats_total
   where r.driver_id in ('00000000-0000-0000-0000-00000000a001',
                         '00000000-0000-0000-0000-00000000a002',
                         '00000000-0000-0000-0000-00000000a003')
     and r.depart_ms <= public.now_ms()
     and not exists (select 1 from public.bookings b where b.ride_id = r.id and b.status = 'BOOKED');
$$;
revoke execute on function public.roll_demo_rides() from public, anon, authenticated;

select cron.unschedule('uniride-demo-rides') where exists (select 1 from cron.job where jobname = 'uniride-demo-rides');
select cron.schedule('uniride-demo-rides', '5 * * * *', 'select public.roll_demo_rides()');
select public.roll_demo_rides();
