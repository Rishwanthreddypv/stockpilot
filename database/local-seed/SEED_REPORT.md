# StockPilot local seed report

**Catalog correction and three-role authentication: PASS.** The original seed inserted 120,000 rows. The catalog correction renamed those same 120,000 rows in place. A repeat rename changed zero rows, and a repeat seed inserted zero rows.

| Database check | Actual result |
| --- | --- |
| Database and role | `stockpilot_db`, `postgres` |
| Host, port, and PostgreSQL version | `127.0.0.1:5433`, 19.0 |
| Original seed backup | `stockpilot_db-20261228-142041-ae489611.dump`, 20,391 bytes |
| Backup before first authentication provisioning | `stockpilot_db-before-auth-20261228-142518-09f260ed.dump`, 1,729,957 bytes |
| Backup before this correction | `stockpilot_db-before-catalog-20261228-143206-24b7666b.dump`, 1,730,109 bytes |
| Final inventory | 120,009 total, including 120,000 seed items and all nine original items |
| Duplicate SKUs | 0 |
| Product names | All 120,000 matched the catalog. Longest was 70 characters against the 255-character limit. |
| Preserved item data | All nine original rows and all non-name fields on every item matched exactly before and after the rename. |
| Movements, alerts, and jobs | Unchanged at 23 movements, 2 alerts, and 25 jobs, including 2 email jobs. No email jobs were added. |
| Database size after correction | 60,135,967 bytes (57 MB reported by PostgreSQL) |

The backups are in `%LOCALAPPDATA%\StockPilot\local-seed-backups` and each archive passed `pg_restore --list`. The live schema had generated item IDs, unique SKUs, required fields, and foreign keys from movements and alerts. It had no application-defined triggers on the inspected inventory and queue tables. The live table lacked the entity's named nonnegative-stock constraint. The verification checked all seeded stock values directly. No schema changes were made.

## Authentication

The local backend used schema validation with the worker and administrator bootstrap disabled. The existing ADMIN and STAFF credentials still worked after the credential-file update. The authenticated local user API created the MANAGER with HTTP 201 and used the application's BCrypt password encoder.

| Role | Test email | Correct password | Wrong password |
| --- | --- | --- | --- |
| ADMIN | `seed-admin@example.com` | HTTP 200, Bearer token and ADMIN role | HTTP 401 |
| STAFF | `seed-staff@example.com` | HTTP 200, Bearer token and STAFF role | HTTP 401 |
| MANAGER | `seed-manager@example.com` | HTTP 200, Bearer token and MANAGER role | HTTP 401 |

Retrieve the passwords locally from `database/local-seed/.env.seed-auth/known.json`. The file is Git-ignored and its Windows permissions grant access only to the current user.

## Persisted manual examples

The stored name includes the bracketed SKU after the product description.

| SKU | Product description | On hand | Reorder level | Reorder quantity |
| --- | --- | ---: | ---: | ---: |
| `SEED120K-000001` | Dell Latitude 5450 laptop, 14-inch | 17 | 6 | 11 |
| `SEED120K-010003` | Lenovo ThinkPad E14 Gen 6 laptop, graphite | 36 | 36 | 73 |
| `SEED120K-030000` | HP Pro Mini 400 desktop, black | 16 | 17 | 48 |
| `SEED120K-030001` | Logitech M185 wireless mouse, grey | 16 | 18 | 49 |
| `SEED120K-042222` | Logitech C920s HD Pro webcam | 0 | 35 | 58 |
| `SEED120K-055000` | SanDisk Extreme Portable SSD, 1 TB | 62 | 33 | 56 |
| `SEED120K-055001` | JK Copier A4 paper, 75 gsm ream | 32 | 34 | 57 |
| `SEED120K-060000` | Classmate ruled exercise notebook, 120 pages | 0 | 29 | 15 |
| `SEED120K-079999` | Kangaro two-hole paper punch, blue | 761 | 12 | 63 |
| `SEED120K-080003` | 3M Scotch heavy-duty carton sealing tape, clear | 16 | 16 | 67 |
| `SEED120K-090000` | Bosch Professional GSB 18V cordless drill | 5 | 5 | 53 |
| `SEED120K-100000` | Stanley FATMAX tape measure, 5 m | 44 | 33 | 42 |
| `SEED120K-100001` | Brother HL-L2460DW laser printer, monochrome | 32 | 34 | 43 |
| `SEED120K-110004` | Epson EB-FH52 meeting-room projector | 283 | 29 | 35 |
| `SEED120K-120000` | Seagate Expansion portable hard drive, 2 TB | 267 | 17 | 20 |

Verification was limited to the local database and authentication. Cleanup was not run.
