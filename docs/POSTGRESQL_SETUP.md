# CarbonWise — PostgreSQL 16 Setup & Migration Guide

> **Verification Honesty:** Live execution against PostgreSQL 16 is currently **BLOCKED** in this local Windows environment because PostgreSQL / `psql` is not installed. Schema and JPA mappings were verified against **H2 in PostgreSQL compatibility mode** (`MODE=PostgreSQL`) during live JAR ↔ Flask E2E runs. Do **not** declare PostgreSQL production verified until the commands below succeed on a real PostgreSQL 16 instance.

## 1. Migration Sequence (V1 Baseline → V4)

| Version | File | Purpose | Idempotent |
| :---: | --- | --- | :---: |
| **V1 (Baseline)** | `carbonwise-backend/sql/schema.sql` | Full canonical baseline (21 tables, CHECK bounds, FKs, unique constraints, indexes) | Yes (`IF NOT EXISTS`) |
| **V2** | `carbonwise-backend/sql/migrations/V2__constraints_and_indexes.sql` | Composite indexes + `fk_sensors_city` (`NOT VALID` guarded `DO $$`) | Yes |
| **V3** | `carbonwise-backend/sql/migrations/V3__households_and_electricity.sql` | `households`, `electricity_consumptions`, unique period constraint, 4 indexes | Yes |
| **V4** | `carbonwise-backend/sql/migrations/V4__data_providers.sql` | `carbon_intensity` provenance columns + `provider_configs`, `provider_health`, `weather_observations`, `renewable_snapshots`, `provider_audit_logs` | Yes |

## 2. Fresh PostgreSQL 16 Setup (Local / Staging / Render)

### Install PostgreSQL 16 on Windows (if missing)
```powershell
winget install --id PostgreSQL.PostgreSQL.16 -e
```

### Create Database & Least-Privilege Role
```sql
CREATE ROLE carbonwise_app WITH LOGIN PASSWORD 'REPLACE_WITH_STRONG_PASSWORD';
CREATE DATABASE carbonwise OWNER carbonwise_app;
\c carbonwise
```

### Apply Baseline & Incremental Migrations
```bash
# Option A: Fresh empty database (applies V1-V4 definitions via canonical schema.sql)
psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f carbonwise-backend/sql/schema.sql

# Option B: Existing database upgrade (safe, non-destructive, idempotent)
psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f carbonwise-backend/sql/migrations/V2__constraints_and_indexes.sql
psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f carbonwise-backend/sql/migrations/V3__households_and_electricity.sql
psql "$DATABASE_URL" -v ON_ERROR_STOP=1 -f carbonwise-backend/sql/migrations/V4__data_providers.sql
```

### Validate Constraints, Indexes & Foreign Keys
```sql
-- Confirm all 21 tables exist
SELECT table_name FROM information_schema.tables
WHERE table_schema = 'public' ORDER BY table_name;

-- Confirm unique constraint on electricity readings
SELECT conname, contype FROM pg_constraint
WHERE conrelid = 'electricity_consumptions'::regclass;

-- Validate legacy NOT VALID FK once data is clean
ALTER TABLE sensors VALIDATE CONSTRAINT fk_sensors_city;

-- Confirm indexes
SELECT tablename, indexname FROM pg_indexes
WHERE schemaname = 'public' ORDER BY tablename, indexname;
```

## 3. Production Startup (`ddl-auto: validate`)
```bash
SPRING_PROFILES_ACTIVE=prod \
SPRING_DATASOURCE_URL="jdbc:postgresql://<host>:5432/carbonwise?sslmode=require" \
SPRING_DATASOURCE_USERNAME="carbonwise_app" \
SPRING_DATASOURCE_PASSWORD="<secret>" \
SPRING_JPA_DDL_AUTO=validate \
JWT_SECRET="<random-32+-byte-secret>" \
AI_SERVER_URL="https://<carbonwise-ai-url>" \
java -jar carbonwise-backend/target/carbonwise-backend-1.0.0.jar
```
Check `GET /health` returns `"database": "up"`.

## 4. Tenant Isolation & Transaction Rules
- Every user-owned table (`devices`, `schedules`, `households`, `electricity_consumptions`, `notifications`, `reports`, `carbon_history`) carries `user_id` with `ON DELETE CASCADE`.
- Service/controller layers enforce `SecurityUtils.resolveTargetUserId` / `requireOwnershipOrAdmin` so non-owners receive `403 Forbidden`.
- Household creation/update/delete, single-primary switching, provider config/credential updates, and audit writes execute inside Spring `@Transactional` boundaries.
- Duplicate electricity periods are blocked both by service check and database `UNIQUE (household_id, entry_type, period_start, period_end)` → HTTP `409 Conflict`.

## 5. Backups & Recovery
- Use Render automated daily backups or `pg_dump --format=custom --file=carbonwise_backup.dump "$DATABASE_URL"`.
- Never run `DROP TABLE`, `TRUNCATE`, or `ddl-auto: create-drop` against staging or production databases.
