-- Veila: accounts, families, children and their devices.
-- Every table has Row Level Security on and no policies: only the Veila server
-- (with the secret key) reads or writes. Apps and browsers never touch tables directly.

create extension if not exists pgcrypto;

create table if not exists public.families (
  id uuid primary key default gen_random_uuid(),
  name text not null default '',
  created_at timestamptz not null default now()
);

create table if not exists public.profiles (
  user_id uuid primary key references auth.users on delete cascade,
  name text not null default '',
  account_type text not null default 'parent' check (account_type in ('parent', 'self')),
  family_id uuid references public.families on delete set null,
  plan text not null default 'trial',
  trial_ends_at timestamptz not null default now() + interval '30 days',
  created_at timestamptz not null default now()
);

create table if not exists public.family_members (
  family_id uuid not null references public.families on delete cascade,
  user_id uuid not null references auth.users on delete cascade,
  role text not null default 'parent' check (role in ('owner', 'parent')),
  created_at timestamptz not null default now(),
  primary key (family_id, user_id)
);

-- A child (or, in self mode, the user themself). Settings apply to all of the child's devices.
create table if not exists public.children (
  id uuid primary key default gen_random_uuid(),
  family_id uuid not null references public.families on delete cascade,
  name text not null,
  kind text not null default 'child' check (kind in ('child', 'self')),
  color text not null default '',
  settings jsonb not null,
  version int not null default 1,
  lock_until timestamptz,
  pass_until timestamptz,
  pending jsonb,
  pending_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.devices (
  id uuid primary key default gen_random_uuid(),
  child_id uuid not null references public.children on delete cascade,
  family_id uuid not null references public.families on delete cascade,
  token_hash text not null,
  name text not null default '',
  platform text not null default 'android',
  report jsonb not null default '{}'::jsonb,
  last_seen timestamptz not null default now(),
  created_at timestamptz not null default now()
);

-- One-time codes: connect a child's device, or invite another parent.
create table if not exists public.codes (
  code text primary key,
  kind text not null check (kind in ('device', 'parent')),
  family_id uuid not null references public.families on delete cascade,
  child_id uuid references public.children on delete cascade,
  expires_at timestamptz not null,
  created_at timestamptz not null default now()
);

create table if not exists public.activity (
  id bigserial primary key,
  family_id uuid not null references public.families on delete cascade,
  child_id uuid references public.children on delete cascade,
  kind text not null,
  detail text not null default '',
  created_at timestamptz not null default now()
);

create index if not exists children_family_idx on public.children (family_id);
create index if not exists devices_child_idx on public.devices (child_id);
create index if not exists members_user_idx on public.family_members (user_id);
create index if not exists activity_family_idx on public.activity (family_id, created_at desc);

alter table public.families enable row level security;
alter table public.profiles enable row level security;
alter table public.family_members enable row level security;
alter table public.children enable row level security;
alter table public.devices enable row level security;
alter table public.codes enable row level security;
alter table public.activity enable row level security;
