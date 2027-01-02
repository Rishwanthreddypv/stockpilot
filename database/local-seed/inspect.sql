\set ON_ERROR_STOP on
BEGIN READ ONLY;
\ir guard.sql

SELECT table_name, column_name, data_type, is_nullable, column_default, is_identity, character_maximum_length
FROM information_schema.columns
WHERE table_schema = 'public'
  AND table_name IN ('items', 'app_users', 'stock_movements', 'low_stock_alerts', 'background_jobs')
ORDER BY table_name, ordinal_position;

SELECT conrelid::regclass AS table_name, conname, pg_get_constraintdef(oid) AS definition
FROM pg_constraint
WHERE conrelid IN ('public.items'::regclass, 'public.app_users'::regclass,
                  'public.stock_movements'::regclass, 'public.low_stock_alerts'::regclass,
                  'public.background_jobs'::regclass)
   OR confrelid = 'public.items'::regclass
ORDER BY 1, 2;

SELECT tablename, indexname, indexdef FROM pg_indexes
WHERE schemaname = 'public'
  AND tablename IN ('items', 'app_users', 'stock_movements', 'low_stock_alerts', 'background_jobs')
ORDER BY tablename, indexname;

SELECT tgrelid::regclass AS table_name, tgenabled, pg_get_triggerdef(oid) AS definition
FROM pg_trigger WHERE NOT tgisinternal
  AND tgrelid IN ('public.items'::regclass, 'public.stock_movements'::regclass,
                  'public.low_stock_alerts'::regclass, 'public.background_jobs'::regclass);

SELECT count(*) AS total_items, count(*) FILTER (WHERE sku LIKE 'SEED120K-%') AS seed_items FROM public.items;
SELECT (SELECT count(*) FROM public.stock_movements) AS movements,
       (SELECT count(*) FROM public.low_stock_alerts) AS alerts,
       (SELECT count(*) FROM public.background_jobs) AS jobs,
       (SELECT count(*) FROM public.background_jobs WHERE type = 'SEND_ALERT') AS email_jobs,
       (SELECT count(*) FROM public.app_users WHERE enabled AND role = 'ADMIN') AS enabled_admins,
       (SELECT count(*) FROM public.app_users WHERE enabled AND role = 'STAFF') AS enabled_staff,
       pg_database_size(current_database()) AS database_bytes;
COMMIT;
