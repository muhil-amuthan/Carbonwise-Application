# CarbonWise — Household & Electricity Database Extension

For core tables (`users`, `devices`, `schedules`, `carbon_intensity`, `sensors`, `sensor_data`, `renewable_data`, `reports`, `notifications`, etc.), see the root [`DATABASE_SCHEMA.md`](../DATABASE_SCHEMA.md) and [`carbonwise-backend/sql/schema.sql`](../carbonwise-backend/sql/schema.sql).

## Migration History
- `V2__constraints_and_indexes.sql` — Hardening constraints and composite indexes for core tables.
- **`V3__households_and_electricity.sql`** — Non-destructive, idempotent (`CREATE TABLE IF NOT EXISTS` / `CREATE INDEX IF NOT EXISTS`) migration adding `households` and `electricity_consumptions`.

---

## 1. `households`

Stores user-owned households, optional home coordinates/address, and resolved grid-region metadata.

| Column | Type | Constraints | Notes |
| --- | --- | --- | --- |
| `id` | `VARCHAR(64)` | `PRIMARY KEY` | UUID string |
| `user_id` | `VARCHAR(64)` | `NOT NULL`, `FK → users(id) ON DELETE CASCADE` | Tenant owner |
| `name` | `VARCHAR(120)` | `NOT NULL` | Display label |
| `address` | `TEXT` | nullable | Street address |
| `city` | `VARCHAR(100)` | nullable | City |
| `state` | `VARCHAR(100)` | nullable | State / province |
| `country` | `VARCHAR(100)` | nullable | Country (India fallback if no lat/lng) |
| `latitude` | `DOUBLE PRECISION` | `CHECK (-90..90)` | Paired with `longitude` by service validation |
| `longitude` | `DOUBLE PRECISION` | `CHECK (-180..180)` | Paired with `latitude` by service validation |
| `grid_region` | `VARCHAR(64)` | `NOT NULL` | `IN_NATIONAL_GRID_PROXY` or `UNSUPPORTED` |
| `location_source` | `VARCHAR(24)` | `NOT NULL`, `CHECK` (`MANUAL`, `MAP_PIN`, `GPS`) | Provenance of coordinates |
| `meter_number` | `VARCHAR(100)` | nullable | Utility meter reference |
| `occupants` | `INTEGER` | `CHECK (> 0)` | Optional occupant count |
| `area_sqm` | `DOUBLE PRECISION` | `CHECK (> 0)` | Optional floor area |
| `is_primary` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Enforced single-primary per user in `HouseholdService` |
| `created_at` | `TIMESTAMP` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Created timestamp |
| `updated_at` | `TIMESTAMP` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Updated timestamp |

**Indexes:**
- `idx_households_user` on `(user_id)`
- `idx_households_grid_region` on `(grid_region)`

---

## 2. `electricity_consumptions`

Stores manual and future smart-meter electricity consumption records linked to a household.

| Column | Type | Constraints | Notes |
| --- | --- | --- | --- |
| `id` | `VARCHAR(64)` | `PRIMARY KEY` | UUID string |
| `household_id` | `VARCHAR(64)` | `NOT NULL`, `FK → households(id) ON DELETE CASCADE` | Linked household |
| `user_id` | `VARCHAR(64)` | `NOT NULL`, `FK → users(id) ON DELETE CASCADE` | Denormalized tenant owner for isolation queries |
| `entry_type` | `VARCHAR(16)` | `NOT NULL`, `CHECK` (`DAILY`, `MONTHLY`) | Reporting granularity |
| `consumption_kwh` | `DOUBLE PRECISION` | `NOT NULL`, `CHECK (>= 0)` | Direct or meter-derived kWh |
| `meter_reading` | `DOUBLE PRECISION` | `CHECK (>= 0)` | Current meter reading |
| `previous_meter_reading` | `DOUBLE PRECISION` | `CHECK (>= 0)` | Previous meter reading |
| `period_start` | `TIMESTAMP` | `NOT NULL` | Start of billing/usage window |
| `period_end` | `TIMESTAMP` | `NOT NULL`, `CHECK (period_end > period_start)` | End of window |
| `reading_source` | `VARCHAR(24)` | `NOT NULL`, `CHECK` (`MANUAL`, `SMART_METER`) | Entry origin |
| `meter_id` | `VARCHAR(100)` | nullable | Optional meter identifier |
| `notes` | `TEXT` | nullable | Optional note |
| `created_at` | `TIMESTAMP` | `NOT NULL DEFAULT CURRENT_TIMESTAMP` | Created timestamp |

**Unique Constraint:**
- `UNIQUE (household_id, entry_type, period_start, period_end)` — prevents duplicate readings (mapped to HTTP `409 Conflict` via `DuplicateReadingException`).

**Indexes:**
- `idx_electricity_household_period` on `(household_id, period_start DESC)`
- `idx_electricity_user` on `(user_id)`

---

## 3. Verification Status
- Schema and JPA mappings executed cleanly in **H2 PostgreSQL compatibility mode** during the `17/17` live JAR ↔ Flask E2E test suite (`2026-12-25`).
- Direct execution against **PostgreSQL 16** remains **BLOCKED** locally (`psql` / PostgreSQL server not installed). Before production deployment, run `sql/schema.sql` (fresh DB) or `sql/migrations/V3__households_and_electricity.sql` (existing DB) and start Spring Boot with `SPRING_PROFILES_ACTIVE=prod` (`ddl-auto: validate`).


---

## 4. External Data Provider Tables (`V4__data_providers.sql`)

Non-destructive, idempotent migration extending `carbon_intensity` (adds nullable `source_provider`, `classification`, `is_live`, `fetched_at`) and creating 5 tables:

- **`provider_configs`** — Per-provider admin configuration (`provider_key` PK, `category`, `display_name`, `enabled`, `is_preferred`, `priority`, `base_url`, `supported_regions`, `refresh_interval_seconds`, `timeout_ms`, `credential_env_key`, `encrypted_credential` AES-256-GCM ciphertext only, `updated_at`).
- **`provider_health`** — Health telemetry (`provider_key` PK/FK cascade, `status`, `last_attempt_at`, `last_success_at`, `last_error_code`, sanitized `last_error_message`, `consecutive_failures`, `latency_ms`, `rate_limit_remaining`, `rate_limit_reset_at`, `updated_at`).
- **`weather_observations`** — Normalized UTC weather observations (`provider`, `region`, `latitude`, `longitude`, `observation_type`, `temperature_c`, `humidity_percent`, `wind_speed_ms`, `cloud_coverage_percent`, `weather_condition`, `weather_description`, `observed_at`, `fetched_at`, `is_live`, `classification`). Index: `idx_weather_region_time`.
- **`renewable_snapshots`** — Renewable generation & energy-mix snapshots (`provider`, `region`, `classification`, nullable percentage & MW columns, `source_note`, `observed_at`, `fetched_at`, `is_live`). Index: `idx_renewable_region_time`.
- **`provider_audit_logs`** — Sanitized admin & sync-failure audit trail (`actor_user_id`, `provider_key`, `action`, `details`, `created_at`). Index: `idx_provider_audit_key_time`.

**Verification note (2026-12-25):** Verified via H2 PostgreSQL compatibility mode in `e2e_providers.py` (`9/9`) and `e2e_household.py` (`17/17`). Live execution of `V4__data_providers.sql` on PostgreSQL 16 remains **BLOCKED** locally (`psql`/server not installed).
