\set ON_ERROR_STOP on
BEGIN;
\ir guard.sql
\if :{?backup_verified}
\else
    \set backup_verified false
\endif
\if :backup_verified
\else
    DO $$ BEGIN RAISE EXCEPTION 'Verify a fresh backup before seeding'; END $$;
\endif

SET LOCAL lock_timeout = '5s';
LOCK TABLE public.items IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE public.app_users, public.stock_movements, public.low_stock_alerts, public.background_jobs IN SHARE MODE;
\ir catalog.sql

DO $$
DECLARE
    existing_seed bigint;
    inserted bigint;
    original_items bigint;
    original_alerts bigint;
    original_jobs bigint;
    original_email_jobs bigint;
    original_movements bigint;
    original_users bigint;
BEGIN
    IF (SELECT relkind FROM pg_class WHERE oid = 'public.items'::regclass) <> 'r'
       OR pg_get_serial_sequence('public.items', 'id') IS NULL
       OR EXISTS (SELECT FROM pg_trigger WHERE tgrelid = 'public.items'::regclass
                   AND NOT tgisinternal AND tgenabled <> 'D')
       OR EXISTS (SELECT FROM pg_rewrite WHERE ev_class = 'public.items'::regclass) THEN
        RAISE EXCEPTION 'Unexpected items table, ID generation, trigger, or rewrite rule; inspect the schema first';
    END IF;

    SELECT count(*) FILTER (WHERE sku LIKE 'SEED120K-%'),
           count(*) FILTER (WHERE sku NOT LIKE 'SEED120K-%')
      INTO existing_seed, original_items FROM public.items;
    IF existing_seed <> 0 THEN
        IF existing_seed = 120000 AND NOT EXISTS (
            SELECT FROM public.items WHERE sku LIKE 'SEED120K-%'
              AND (sku !~ '^SEED120K-[0-9]{6}$'
                   OR sku COLLATE "C" NOT BETWEEN 'SEED120K-000001' AND 'SEED120K-120000'
                   OR right(name, length(sku) + 3) IS DISTINCT FROM (' [' || sku || ']'))
        ) AND (SELECT count(DISTINCT sku) FROM public.items WHERE sku LIKE 'SEED120K-%') = 120000 THEN
            RAISE NOTICE 'Found the complete seed dataset; inserted 0 rows. Run verify.sql.';
            RETURN;
        END IF;
        RAISE EXCEPTION 'Found % rows under the reserved prefix; resolve this conflict before seeding', existing_seed;
    END IF;

    SELECT count(*) INTO original_alerts FROM public.low_stock_alerts;
    SELECT count(*), count(*) FILTER (WHERE type = 'SEND_ALERT')
      INTO original_jobs, original_email_jobs FROM public.background_jobs;
    SELECT count(*) INTO original_movements FROM public.stock_movements;
    SELECT count(*) INTO original_users FROM public.app_users;

    WITH inventory AS (
        SELECT n, sku, name,
               CASE WHEN n BETWEEN 55001 AND 100000 AND n % 4 = 0 THEN 'pack' ELSE 'each' END AS unit,
               5 + n % 36 AS threshold, 10 + n % 71 AS reorder_qty,
               CASE n WHEN 1 THEN 0 WHEN 30000 THEN 1 WHEN 60000 THEN 2
                      WHEN 90000 THEN 3 WHEN 120000 THEN 4 ELSE n % 5 END AS stock_state
        FROM seed_catalog
    )
    INSERT INTO public.items (sku, name, unit, on_hand, reorder_level, reorder_qty,
                              low_stock_active, created_at, updated_at)
    SELECT sku, name, unit,
           CASE stock_state WHEN 0 THEN threshold + 10 + n % 41
                            WHEN 1 THEN threshold - 1 - n % 4
                            WHEN 2 THEN 0
                            WHEN 3 THEN threshold
                            ELSE threshold + 250 + n % 500 END,
           threshold, reorder_qty, false, LOCALTIMESTAMP, LOCALTIMESTAMP
    FROM inventory;

    GET DIAGNOSTICS inserted = ROW_COUNT;
    IF inserted <> 120000
       OR (SELECT count(*) FROM public.items WHERE sku LIKE 'SEED120K-%') <> 120000
       OR (SELECT count(*) FROM public.items WHERE sku NOT LIKE 'SEED120K-%') <> original_items
       OR (SELECT count(*) FROM public.low_stock_alerts) <> original_alerts
       OR (SELECT count(*) FROM public.background_jobs) <> original_jobs
       OR (SELECT count(*) FROM public.background_jobs WHERE type = 'SEND_ALERT') <> original_email_jobs
       OR (SELECT count(*) FROM public.stock_movements) <> original_movements
       OR (SELECT count(*) FROM public.app_users) <> original_users THEN
        RAISE EXCEPTION 'Unexpected counts after insert; seed transaction will roll back';
    END IF;

    RAISE NOTICE 'Non-seed items: %. Inserted: %. Alerts: % -> %. Jobs: % -> %. Email jobs: % -> %.',
        original_items, inserted, original_alerts, original_alerts, original_jobs, original_jobs,
        original_email_jobs, original_email_jobs;
END
$$;

COMMIT;
