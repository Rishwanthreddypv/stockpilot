\set ON_ERROR_STOP on
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
\ir guard.sql

SELECT count(*) AS total_items,
       count(*) FILTER (WHERE sku NOT LIKE 'SEED120K-%') AS non_seed_items,
       count(*) FILTER (WHERE sku LIKE 'SEED120K-%') AS seed_items
FROM public.items;

SELECT count(*) AS duplicate_skus FROM (SELECT sku FROM public.items GROUP BY sku HAVING count(*) > 1) duplicates;

SELECT count(*) FILTER (WHERE on_hand = 0) AS zero_stock,
       count(*) FILTER (WHERE on_hand > 0 AND on_hand < reorder_level) AS positive_low_stock,
       count(*) FILTER (WHERE on_hand = reorder_level) AS at_threshold,
       count(*) FILTER (WHERE on_hand > reorder_level AND on_hand < reorder_level + 250) AS healthy_stock,
       count(*) FILTER (WHERE on_hand >= reorder_level + 250) AS high_stock
FROM public.items WHERE sku LIKE 'SEED120K-%';

SELECT (SELECT count(*) FROM public.stock_movements) AS movement_count,
       (SELECT count(*) FROM public.low_stock_alerts) AS alert_count,
       (SELECT count(*) FROM public.background_jobs) AS job_count,
       (SELECT count(*) FROM public.background_jobs WHERE type = 'SEND_ALERT') AS email_job_count,
       pg_database_size(current_database()) AS database_bytes,
       pg_size_pretty(pg_database_size(current_database())) AS database_size;

SELECT id, sku, name, unit, on_hand, reorder_level, reorder_qty,
       on_hand < reorder_level AS low_stock
FROM public.items
WHERE sku IN ('SEED120K-000001', 'SEED120K-010003', 'SEED120K-030000',
              'SEED120K-030001', 'SEED120K-042222', 'SEED120K-055000',
              'SEED120K-055001', 'SEED120K-060000', 'SEED120K-079999',
              'SEED120K-080003', 'SEED120K-090000', 'SEED120K-100000',
              'SEED120K-100001', 'SEED120K-110004', 'SEED120K-120000')
ORDER BY sku;

DO $$
BEGIN
    IF (SELECT count(*) FROM public.items WHERE sku LIKE 'SEED120K-%') <> 120000
       OR EXISTS (SELECT FROM public.items GROUP BY sku HAVING count(*) > 1)
       OR EXISTS (
           SELECT FROM public.items WHERE sku LIKE 'SEED120K-%'
             AND (id IS NULL OR id <= 0 OR sku !~ '^SEED120K-[0-9]{6}$'
                  OR sku COLLATE "C" NOT BETWEEN 'SEED120K-000001' AND 'SEED120K-120000'
                  OR name IS NULL OR name !~ '[^[:space:]]' OR length(name) > 255
                  OR right(name, length(sku) + 3) IS DISTINCT FROM (' [' || sku || ']')
                  OR unit IS NULL OR unit !~ '[^[:space:]]'
                  OR on_hand IS NULL OR on_hand < 0 OR reorder_level IS NULL OR reorder_level < 0
                  OR reorder_qty IS NULL OR reorder_qty <= 0 OR created_at IS NULL OR updated_at IS NULL
                  OR low_stock_active IS NULL)
       ) THEN
        RAISE EXCEPTION 'The seed count, SKU uniqueness, or required item values failed verification';
    END IF;
END
$$;
COMMIT;
