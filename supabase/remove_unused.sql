-- UniRide: removes what older versions left in the database and the app no longer uses.
-- Run once in Supabase: SQL Editor -> New query -> paste -> Run. Safe to run again.
-- It deletes no rides, bookings, accounts or other data the app uses.

-- 1. The hourly job and function that moved the old demo rides forward (keep_demo_rides.sql).
do $$
begin
  perform cron.unschedule('uniride-demo-rides');
exception when others then null;   -- pg_cron not installed, or the job is already gone
end $$;
drop function if exists public.roll_demo_rides();

-- 2. The first version of cancel_booking, without a reason (replaced by cancel_booking(bigint, text)).
drop function if exists public.cancel_booking(bigint);

-- 3. Anything else in the public schema that UniRide does not use. This only LISTS it (nothing is
--    deleted), so you can check it first. An empty result means the database is clean.
select 'table or view' as kind, table_name as name
  from information_schema.tables
 where table_schema = 'public'
   and table_name not in ('profiles', 'rides', 'bookings', 'ratings', 'reports', 'blocks', 'requests',
                          'messages', 'ride_locations', 'places', 'push_tokens', 'drivers')
union all
select 'function', p.proname || '(' || pg_get_function_identity_arguments(p.oid) || ')'
  from pg_proc p join pg_namespace n on n.oid = p.pronamespace
 where n.nspname = 'public'
   and p.proname not in ('handle_new_user', 'now_ms', 'book_seat', 'cancel_booking', 'cancel_ride', 'start_trip', 'end_trip',
                         'accept_request', 'delete_my_account', 'on_ride', 'can_share', 'stamp_now', 'add_place',
                         'save_push_token', 'drop_push_token')
union all
select 'storage bucket', name from storage.buckets;
