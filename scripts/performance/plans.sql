\set ON_ERROR_STOP on
\pset pager off

DO $$ BEGIN
    IF current_database() <> 'stockpilot_performance' THEN
        RAISE EXCEPTION 'Use the dedicated stockpilot_performance database';
    END IF;
END $$;

SELECT id::text AS employee FROM app_users WHERE email = 'performance-actor-1@example.test' \gset
SELECT created_at AS cursor_at, id AS cursor_id FROM stock_movements
ORDER BY created_at DESC, id DESC OFFSET 60000 LIMIT 1 \gset
SELECT indexname, indexdef FROM pg_indexes
WHERE schemaname = current_schema() AND tablename IN ('items', 'stock_movements')
ORDER BY tablename, indexname;

\echo First page, joined SKU
EXPLAIN (ANALYZE, BUFFERS) SELECT m.*, i.sku FROM stock_movements m JOIN items i ON i.id=m.item_id
ORDER BY m.created_at DESC, m.id DESC LIMIT 20;

\echo Deep offset, joined SKU
EXPLAIN (ANALYZE, BUFFERS) SELECT m.*, i.sku FROM stock_movements m JOIN items i ON i.id=m.item_id
ORDER BY m.created_at DESC, m.id DESC OFFSET 100000 LIMIT 20;

\echo Movement total for page metadata
EXPLAIN (ANALYZE, BUFFERS) SELECT count(*) FROM stock_movements;

\echo Date only
EXPLAIN (ANALYZE, BUFFERS) SELECT m.*, i.sku FROM stock_movements m JOIN items i ON i.id=m.item_id
WHERE m.created_at >= timestamp '2025-02-10' AND m.created_at < timestamp '2025-02-16'
ORDER BY m.created_at DESC, m.id DESC LIMIT 20;

\echo Employee only
EXPLAIN (ANALYZE, BUFFERS) SELECT m.*, i.sku FROM stock_movements m JOIN items i ON i.id=m.item_id
WHERE m.created_by = :'employee' ORDER BY m.created_at DESC, m.id DESC LIMIT 20;

\echo Combined date, employee, status and type
EXPLAIN (ANALYZE, BUFFERS) SELECT m.*, i.sku FROM stock_movements m JOIN items i ON i.id=m.item_id
WHERE m.created_by = :'employee' AND m.created_at >= timestamp '2025-02-10' AND m.created_at < timestamp '2025-02-16'
  AND m.type='OUT' AND m.status='COMPLETED' ORDER BY m.created_at DESC, m.id DESC LIMIT 20;

\echo CSV batch, compound predicate only
EXPLAIN (ANALYZE, BUFFERS) SELECT m.*, i.sku FROM stock_movements m JOIN items i ON i.id=m.item_id
WHERE (m.created_at < :'cursor_at' OR (m.created_at = :'cursor_at' AND m.id < :'cursor_id'))
ORDER BY m.created_at DESC, m.id DESC LIMIT 501;

\echo CSV batch, compound predicate plus timestamp bound
EXPLAIN (ANALYZE, BUFFERS) SELECT m.*, i.sku FROM stock_movements m JOIN items i ON i.id=m.item_id
WHERE m.created_at <= :'cursor_at' AND (m.created_at < :'cursor_at' OR (m.created_at = :'cursor_at' AND m.id < :'cursor_id'))
ORDER BY m.created_at DESC, m.id DESC LIMIT 501;

\echo Inventory substring search and low-only predicate
EXPLAIN (ANALYZE, BUFFERS) SELECT i.* FROM items i
WHERE (position('perf-01' in lower(i.sku)) > 0 OR position('perf-01' in lower(i.name)) > 0)
  AND i.on_hand < i.reorder_level
ORDER BY i.created_at DESC, i.id DESC LIMIT 20;
