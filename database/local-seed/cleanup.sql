\set ON_ERROR_STOP on
BEGIN;
\ir guard.sql
\if :{?cleanup_confirmed}
\else
    \set cleanup_confirmed false
\endif
\if :cleanup_confirmed
\else
    DO $$ BEGIN RAISE EXCEPTION 'Supply cleanup_confirmed=true only for an intentional cleanup'; END $$;
\endif

SET LOCAL lock_timeout = '5s';
LOCK TABLE public.items IN SHARE ROW EXCLUSIVE MODE;
LOCK TABLE public.stock_movements, public.low_stock_alerts IN SHARE MODE;

DO $$
DECLARE
    seed_count bigint;
    removed bigint;
BEGIN
    SELECT count(*) INTO seed_count FROM public.items WHERE sku LIKE 'SEED120K-%';
    IF seed_count = 0 THEN
        RAISE NOTICE 'No seed records to remove';
        RETURN;
    END IF;

    -- Refuse partially seeded, edited, or unrecognized records under the reserved prefix.
    IF seed_count <> 120000
       OR (SELECT count(DISTINCT sku) FROM public.items WHERE sku LIKE 'SEED120K-%') <> 120000
       OR EXISTS (
           SELECT FROM public.items WHERE sku LIKE 'SEED120K-%'
             AND (sku !~ '^SEED120K-[0-9]{6}$'
                  OR sku COLLATE "C" NOT BETWEEN 'SEED120K-000001' AND 'SEED120K-120000'
                  OR right(name, length(sku) + 3) IS DISTINCT FROM (' [' || sku || ']')
                  OR created_at IS NULL OR updated_at IS DISTINCT FROM created_at
                  OR low_stock_active IS DISTINCT FROM false)
       ) THEN
        RAISE EXCEPTION 'Cleanup requires the complete, unchanged seed dataset';
    END IF;

    IF (SELECT relkind FROM pg_class WHERE oid = 'public.items'::regclass) <> 'r'
       OR EXISTS (SELECT FROM pg_trigger WHERE tgrelid = 'public.items'::regclass
                   AND NOT tgisinternal AND tgenabled <> 'D')
       OR EXISTS (SELECT FROM pg_rewrite WHERE ev_class = 'public.items'::regclass)
       OR EXISTS (
           SELECT FROM pg_constraint fk
           WHERE fk.contype = 'f' AND fk.confrelid = 'public.items'::regclass
             AND (
                 fk.conrelid IN ('public.stock_movements'::regclass, 'public.low_stock_alerts'::regclass)
                 AND fk.conkey = ARRAY[(SELECT attnum FROM pg_attribute
                     WHERE attrelid = fk.conrelid AND attname = 'item_id' AND NOT attisdropped)]
                 AND fk.confkey = ARRAY[(SELECT attnum FROM pg_attribute
                     WHERE attrelid = fk.confrelid AND attname = 'id' AND NOT attisdropped)]
             ) IS NOT TRUE
       ) THEN
        RAISE EXCEPTION 'Unexpected item trigger, rewrite rule, or foreign key; cleanup stopped';
    END IF;

    IF EXISTS (SELECT FROM public.stock_movements m JOIN public.items i ON i.id = m.item_id
               WHERE i.sku LIKE 'SEED120K-%')
       OR EXISTS (SELECT FROM public.low_stock_alerts a JOIN public.items i ON i.id = a.item_id
                  WHERE i.sku LIKE 'SEED120K-%') THEN
        RAISE EXCEPTION 'Seeded items have movement or alert history; cleanup stopped';
    END IF;

    DELETE FROM public.items WHERE sku LIKE 'SEED120K-%';
    GET DIAGNOSTICS removed = ROW_COUNT;
    IF removed <> 120000 THEN
        RAISE EXCEPTION 'Unexpected delete count: %, rolling back', removed;
    END IF;
    RAISE NOTICE 'Removed % untouched seed items', removed;
END
$$;
COMMIT;
