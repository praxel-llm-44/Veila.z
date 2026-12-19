-- Veila v0.6: parent PIN, requests from a child to the parent, and pausing the filter.

-- The parent code (PIN) that unlocks a child's device. Stored only as a salted hash.
alter table public.families add column if not exists pin_hash text not null default '';
alter table public.families add column if not exists pin_salt text not null default '';

-- Wrong PIN attempts on a device: after 5, the device waits a few minutes.
alter table public.devices add column if not exists pin_fails int not null default 0;
alter table public.devices add column if not exists pin_block_until timestamptz;

-- A parent can pause content filtering for a while (e.g. after approving a request).
alter table public.children add column if not exists free_until timestamptz;

-- A child asks the parent for more time, a site, an app or a blocked page.
create table if not exists public.requests (
  id uuid primary key default gen_random_uuid(),
  family_id uuid not null references public.families on delete cascade,
  child_id uuid not null references public.children on delete cascade,
  device_id uuid references public.devices on delete set null,
  kind text not null check (kind in ('time', 'site', 'app', 'content')),
  target text not null default '',
  status text not null default 'pending' check (status in ('pending', 'approved', 'denied')),
  answer text not null default '',
  created_at timestamptz not null default now(),
  decided_at timestamptz
);
create index if not exists requests_family_idx on public.requests (family_id, created_at desc);
create index if not exists requests_child_idx on public.requests (child_id, created_at desc);
alter table public.requests enable row level security;

grant all on all tables in schema public to service_role;
grant all on all sequences in schema public to service_role;
