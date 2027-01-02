\set ON_ERROR_STOP on

SELECT current_database(), current_user, inet_server_addr(), inet_server_port(),
       current_setting('server_version');

DO $$
BEGIN
    IF current_database() <> 'stockpilot_db'
       OR current_user <> 'postgres' OR session_user <> 'postgres'
       OR inet_server_addr() IS NULL OR inet_server_addr() NOT IN ('127.0.0.1', '::1')
       OR inet_server_port() IS DISTINCT FROM 5433
       OR current_setting('server_version_num')::integer / 10000 <> 19 THEN
        RAISE EXCEPTION 'Expected postgres on local PostgreSQL 19, port 5433, database stockpilot_db';
    END IF;
END
$$;
