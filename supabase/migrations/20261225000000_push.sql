-- Veila v0.9: instant notifications to a parent's phone or computer (Web Push).
create table if not exists public.push_subs (
  endpoint text primary key,
  user_id uuid not null references auth.users on delete cascade,
  family_id uuid not null references public.families on delete cascade,
  p256dh text not null,
  auth text not null,
  created_at timestamptz not null default now()
);
create index if not exists push_subs_family_idx on public.push_subs (family_id);
alter table public.push_subs enable row level security;

grant all on all tables in schema public to service_role;
grant all on all sequences in schema public to service_role;
