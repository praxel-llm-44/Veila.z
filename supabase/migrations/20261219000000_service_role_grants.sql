-- Veila: the server (secret key = service_role) needs explicit access to its tables.
-- New Supabase projects don't grant this automatically.
grant usage on schema public to service_role;
grant all on all tables in schema public to service_role;
grant all on all sequences in schema public to service_role;
alter default privileges in schema public grant all on tables to service_role;
alter default privileges in schema public grant all on sequences to service_role;
