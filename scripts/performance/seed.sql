\set ON_ERROR_STOP on
\timing on

BEGIN;
DO $$
BEGIN
    IF current_database() <> 'stockpilot_performance' THEN
        RAISE EXCEPTION 'Use the dedicated stockpilot_performance database';
    END IF;
    -- Serialize attempts and refuse a database with existing application data.
    PERFORM pg_advisory_xact_lock(240010);
    IF EXISTS (SELECT FROM items) OR EXISTS (SELECT FROM stock_movements)
            OR EXISTS (SELECT FROM low_stock_alerts) OR EXISTS (SELECT FROM background_jobs)
            OR (SELECT count(*) FROM app_users) <> 1
            OR NOT EXISTS (SELECT FROM app_users WHERE email = 'performance-admin@example.test' AND role = 'ADMIN') THEN
        RAISE EXCEPTION 'Expected an empty performance database with only the documented bootstrap account';
    END IF;
END $$;

INSERT INTO items (sku, name, unit, reorder_level, reorder_qty, on_hand, created_at, updated_at, low_stock_active)
SELECT 'PERF-' || lpad(n::text, 4, '0'), 'Benchmark item ' || n, 'each',
       20, 25, n % 51, timestamp '2025-01-01' + n * interval '1 second',
       timestamp '2025-04-01', false
FROM generate_series(1, 500) AS n;

-- Disabled synthetic employees supply real actor IDs. Their copied hash is never printed.
INSERT INTO app_users (name, email, password_hash, role, enabled, created_at, updated_at)
SELECT 'Synthetic employee ' || n, 'performance-actor-' || n || '@example.test',
       a.password_hash, CASE WHEN n % 3 = 0 THEN 'MANAGER' ELSE 'STAFF' END,
       false, timestamp '2025-01-01', timestamp '2025-01-01'
FROM generate_series(1, 48) AS n
CROSS JOIN app_users a WHERE a.email = 'performance-admin@example.test';

WITH refs AS (
    SELECT (SELECT array_agg(id ORDER BY sku) FROM items) AS items,
           (SELECT array_agg(id ORDER BY email) FROM app_users WHERE NOT enabled) AS actors
), rows AS (
    SELECT n, items[1 + ((n / 7 + n * 13) % 500)] AS item_id,
           actors[1 + ((n / 12 + n % 31) % 48)] AS actor,
           (ARRAY['IN', 'OUT', 'ADJUSTMENT'])[1 + n % 3] AS kind,
           CASE WHEN n % 37 = 0 THEN 'PENDING' WHEN n % 23 = 0 THEN 'PROCESSING'
                WHEN n % 17 = 0 THEN 'FAILED' ELSE 'COMPLETED' END AS state,
           timestamp '2025-01-01' + n * interval '1 minute' AS created
    FROM generate_series(1, 120000) AS n CROSS JOIN refs
)
INSERT INTO stock_movements (
    item_id, type, quantity, direction, reason, reference, status, balance_after, failure_reason,
    created_by, created_at, processed_at, idempotency_key, request_fingerprint)
SELECT item_id, kind, 1 + n % 15,
       CASE WHEN kind = 'ADJUSTMENT' THEN CASE WHEN n % 2 = 0 THEN 'INCREASE' ELSE 'DECREASE' END END,
       CASE WHEN kind = 'ADJUSTMENT' THEN 'Synthetic cycle count' END,
       'BENCH-' || n, state, CASE WHEN state = 'COMPLETED' THEN n % 80 END,
       CASE WHEN state = 'FAILED' THEN 'Synthetic insufficient stock' END,
       actor::text, created,
       CASE WHEN state IN ('COMPLETED','FAILED') THEN created + interval '2 seconds' END,
       'benchmark-' || n, md5('stockpilot-perf-' || n)
FROM rows;
COMMIT;

VACUUM (ANALYZE) items, app_users, stock_movements;

SELECT count(*) AS movements, count(DISTINCT created_by) AS employees, count(DISTINCT item_id) AS items,
       min(created_at) AS from_at, max(created_at) AS to_at FROM stock_movements;
SELECT type, status, count(*) FROM stock_movements GROUP BY type,status ORDER BY type,status;
SELECT id AS benchmark_employee_id FROM app_users WHERE email = 'performance-actor-1@example.test';
