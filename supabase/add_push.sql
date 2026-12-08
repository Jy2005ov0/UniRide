-- Push messages: lets a passenger hear within seconds that the driver cancelled (and a driver that a
-- passenger left). Run this once in the Supabase SQL Editor of an existing UniRide project.
-- schema.sql already has it for a new project. The sending is done by supabase/functions/notify-change.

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

notify pgrst, 'reload schema';
