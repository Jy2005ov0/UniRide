-- UniRide: keep only real data.
-- Run once in Supabase: SQL Editor -> New query -> paste -> Run.
--
-- It deletes, for good:
--   * the 3 demo drivers (Aiman, Mei Ling, Karthik, emails ending @demo.uniride),
--   * the accounts the automated online tests made (emails starting cloudtest- or cloudapp-),
--   * and everything those accounts made: rides, bookings, reviews, reports, blocks, requests, chat
--     and live locations. A real student's booking on a demo ride goes too, since that ride is gone.
-- Real students' accounts, and the rides and reviews between real students, are kept.
-- It also stops the hourly job that moved the demo rides forward, and adds delete_my_account(),
-- which lets a logged-in user delete their own account (the online tests use it to clean up after themselves).

-- 1. Stop the demo-ride job (keep_demo_rides.sql), if it was set up.
do $$
begin
  perform cron.unschedule('uniride-demo-rides');
exception when others then null;   -- pg_cron not installed, or the job was never made
end $$;
drop function if exists public.roll_demo_rides();

-- 2. Delete the demo and test accounts. Every table points at profiles with "on delete cascade",
--    so their rides, bookings, reviews, chat and requests go with them.
delete from auth.users
 where email like 'cloudtest-%'
    or email like 'cloudapp-%'
    or id in (select id from public.profiles where email like '%@demo.uniride');

delete from public.profiles
 where email like '%@demo.uniride'
    or email like 'cloudtest-%'
    or email like 'cloudapp-%'
    or id::text like '00000000-0000-0000-0000-00000000a00_';

-- 3. A user can delete their own account (and everything they made).
create or replace function public.delete_my_account() returns boolean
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

notify pgrst, 'reload schema';

-- 4. What is left: the real accounts, with how many rides each has posted.
select p.name, p.email, count(r.id) as rides_posted
  from public.profiles p left join public.rides r on r.driver_id = p.id
 group by p.id, p.name, p.email
 order by p.name;
