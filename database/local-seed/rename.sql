\set ON_ERROR_STOP on
BEGIN;
\ir guard.sql
\if :{?backup_verified}
\else
    \set backup_verified false
\endif
\if :backup_verified
\else
    DO $$ BEGIN RAISE EXCEPTION 'Verify a fresh backup before renaming the catalog'; END $$;
\endif

SET LOCAL lock_timeout = '5s';
LOCK TABLE public.items IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE public.stock_movements, public.low_stock_alerts, public.background_jobs IN SHARE MODE;
\ir catalog.sql

-- Preserve every column except the seed name, including IDs and both timestamps.
CREATE TEMP TABLE items_before ON COMMIT DROP AS
SELECT id, sku, to_jsonb(i) - 'name' AS other_fields,
       CASE WHEN sku NOT LIKE 'SEED120K-%' THEN name END AS original_name
FROM public.items i;

DO $$
DECLARE
    changed bigint;
    movements bigint;
    alerts bigint;
    jobs bigint;
    email_jobs bigint;
    maximum_name integer;
BEGIN
    IF (SELECT relkind FROM pg_class WHERE oid = 'public.items'::regclass) <> 'r'
       OR EXISTS (SELECT FROM pg_trigger WHERE tgrelid = 'public.items'::regclass
                   AND NOT tgisinternal AND tgenabled <> 'D')
       OR EXISTS (SELECT FROM pg_rewrite WHERE ev_class = 'public.items'::regclass) THEN
        RAISE EXCEPTION 'Unexpected items table type, trigger, or rewrite rule';
    END IF;

    SELECT character_maximum_length INTO maximum_name
    FROM information_schema.columns
    WHERE table_schema = 'public' AND table_name = 'items' AND column_name = 'name';
    IF maximum_name IS DISTINCT FROM 255
       OR (SELECT count(*) FROM seed_catalog) <> 120000
       OR EXISTS (SELECT FROM seed_catalog WHERE name IS NULL OR btrim(name) = ''
                   OR length(name) > maximum_name) THEN
        RAISE EXCEPTION 'Unexpected name limit or catalog content';
    END IF;

    IF (SELECT count(*) FROM public.items) <> 120009
       OR (SELECT count(*) FROM public.items WHERE sku LIKE 'SEED120K-%') <> 120000
       OR EXISTS (SELECT FROM public.items GROUP BY sku HAVING count(*) > 1)
       OR EXISTS (
           SELECT FROM seed_catalog catalog LEFT JOIN public.items i USING (sku)
           WHERE i.id IS NULL OR right(i.name, length(catalog.sku) + 3)
                                    IS DISTINCT FROM (' [' || catalog.sku || ']')
       ) THEN
        RAISE EXCEPTION 'The expected 120,000 seed items and nine original items were not found';
    END IF;

    SELECT count(*) INTO movements FROM public.stock_movements;
    SELECT count(*) INTO alerts FROM public.low_stock_alerts;
    SELECT count(*), count(*) FILTER (WHERE type = 'SEND_ALERT') INTO jobs, email_jobs
    FROM public.background_jobs;

    UPDATE public.items i SET name = catalog.name
    FROM seed_catalog catalog WHERE i.sku = catalog.sku AND i.name IS DISTINCT FROM catalog.name;
    GET DIAGNOSTICS changed = ROW_COUNT;

    IF EXISTS (
        SELECT FROM items_before b FULL JOIN public.items i USING (id)
        WHERE b.id IS NULL OR i.id IS NULL
           OR b.other_fields IS DISTINCT FROM (to_jsonb(i) - 'name')
           OR (b.sku NOT LIKE 'SEED120K-%' AND b.original_name IS DISTINCT FROM i.name)
    ) OR EXISTS (
        SELECT FROM seed_catalog catalog LEFT JOIN public.items i USING (sku)
        WHERE i.name IS DISTINCT FROM catalog.name
    ) OR (SELECT count(*) FROM public.stock_movements) <> movements
      OR (SELECT count(*) FROM public.low_stock_alerts) <> alerts
      OR (SELECT count(*) FROM public.background_jobs) <> jobs
      OR (SELECT count(*) FROM public.background_jobs WHERE type = 'SEND_ALERT') <> email_jobs THEN
        RAISE EXCEPTION 'Unexpected row, catalog, movement, alert, or job change; rolling back';
    END IF;

    RAISE NOTICE 'Renamed % items. All nine original rows and all non-name item fields match exactly.', changed;
    RAISE NOTICE 'Movements: %. Alerts: %. Jobs: %. Email jobs: %. Counts match before and after.',
        movements, alerts, jobs, email_jobs;
END
$$;
COMMIT;
