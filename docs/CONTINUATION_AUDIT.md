# CarbonWise — Continuation Audit

**Audit Date:** 2026-12-25  
**Repository:** `https://github.com/muhil-amuthan/Carbonwise-Application`  
**Local Branch:** `main` (at `b9a794a` non-destructive merge over `origin/main` `ec55158`, with uncommitted milestone changes — not pushed)

> **Classification Key:**  
> `Implemented and verified` | `Implemented but not verified` | `Partially implemented` | `Missing` | `Blocked by external dependency`

---

## 1. Toolchain Verification (2026-12-25)

| Tool | Status | Path / Version |
| --- | :---: | --- |
| **Java / `javac`** | Available (`JAVA_HOME` unset globally) | `21.0.11` LTS (`C:\Program Files\Java\jdk-21.0.11`) |
| **Maven (`mvn`)** | Available | `Apache Maven 3.10.3` (`C:\Tools\apache-maven-3.10.3`) |
| **Maven Wrapper (`mvnw`)** | Missing (ignored in `.gitignore`) | Not present in repo |
| **Flutter / Dart** | Available | `Flutter 3.50.3` (stable) / `Dart 3.14.3` (`C:\src\flutter`) |
| **Android SDK** | Partial | `C:\Users\Muhil\AppData\Local\Android\Sdk` (`build-tools 36.0.0`, `ndk 28.2.13676358`, `platforms;android-36` missing; `android-35`/`37.0` incomplete `.installer` only) |
| **Python** | Available (clean system site; `venv_runtime` created for tests) | `Python 3.12.10` |
| **Node / npm** | Available | `v24.20.0` / `11.19.0` |
| **Git / Git LFS** | Available | `2.54.0.windows.1` / `3.8.1` |
| **Docker** | Missing | Not installed (`BLOCKED` — Windows install: `winget install --id Docker.DockerDesktop -e`) |
| **PostgreSQL / `psql`** | Missing | Not installed (`BLOCKED` — Windows install: `winget install --id PostgreSQL.PostgreSQL.16 -e`) |

---

## 2. Product Completeness Matrix

| Module | Classification | Evidence / Gaps |
| --- | :---: | --- |
| **Public website (`frontend/`)** | Partially implemented | Static HTML/CSS/JS dashboard exists; pre-filled login password removed from `index.html`. Demo state remains client-side in `app.js` / `industrial-ui.js`; not a React/Vercel app wired to all backend APIs. |
| **Authentication (Register / Login / Refresh / JWT)** | Implemented and verified *(unit)* | Spring Boot `AuthService`, `JwtUtil`, `SecurityUtils`, `CorsConfig` compile & pass JUnit (`AuthServiceTest`, `SecurityUtilsTest`). Consumer-only signup, refresh rotation, IDOR checks enforced. OTP & forgot-password intentionally return `503` (SMTP/OTP store missing). Live DB auth flow blocked on PostgreSQL. |
| **Household management** | Implemented and verified *(H2 E2E + unit)* | `households` table (`schema.sql`, `V3__households_and_electricity.sql`), `Household` entity/repo/DTO/validation/service/controller (`/api/households` CRUD, multi-household, single-primary switching, `SecurityUtils` tenant isolation returning `403`, cascade delete), web SPA view (`frontend/households.js`), Flutter CRUD screens (`HouseholdsScreen`, `HouseholdFormScreen`, `HouseholdDetailScreen`). Verified via `HouseholdServiceTest`, `17/17` live JAR↔Flask E2E checks, and Flutter tests (`11/11`). Live PostgreSQL execution remains blocked locally. |
| **Map-based location selection (user home pin)** | Implemented and verified *(contract + UI)* | Web uses Leaflet draggable/clickable marker + Nominatim search + optional browser GPS with manual fallback (`frontend/households.js`). Flutter uses `google_maps_flutter` (`HomeLocationPickerScreen`) with tap/drag marker, Nominatim search via `dio`, and manual lat/lng/address fallback when GPS or map tiles are unavailable. Resolves grid region (`IN_NATIONAL_GRID_PROXY` vs `UNSUPPORTED`); never infers electricity consumption from GPS. Live Google Maps tiles require `MAPS_API_KEY`. |
| **Energy monitoring (electricity consumption input)** | Implemented and verified *(H2 E2E + unit)* | `electricity_consumptions` table (`UNIQUE (household_id, entry_type, period_start, period_end)`), manual `DAILY`/`MONTHLY` entries, direct kWh or meter-derived (`meterReading - previousMeterReading`), `SMART_METER` source support, duplicate `409 Conflict` handling (`DuplicateReadingException`), period/non-negative validation, web & Flutter entry/history/filter/delete flows. Verified via `ElectricityConsumptionServiceTest`, `17/17` E2E, `4/4` `node --test`, and Flutter tests. |
| **Carbon calculator** | Implemented and verified *(H2 E2E + unit)* | `Emissions (kgCO2e) = Consumption (kWh) * Carbon intensity (gCO2e/kWh) / 1000` exposed via `GET /api/households/{id}/emissions`, `POST /api/carbon/calculate`, and public `GET /api/carbon/regions`. Priority: `MEASURED` (window DB match) → `ESTIMATED` (nearest DB row or `USER_SUPPLIED`) → `PREDICTED` (Flask 1h RF proxy cached per summary for `IN_NATIONAL_GRID_PROXY`, `isLive: false`) → `UNAVAILABLE` (`null`, never fabricated). Verified via `CarbonCalculationServiceTest` and live JAR↔Flask E2E. |
| **Grid intelligence** | Implemented and verified *(mock + E2E fallback)* | Electricity Maps v3, WattTime v3 (`lbs/MWh -> gCO2e/kWh`), and configurable Official Indian Grid JSON feed (CEA / data.gov.in) adapters + `GridDataService` (TTL cache, stale policy, DB persistence, fallback, RF forecast context hook) + `/api/grid/current`, `/history`, `/forecast`. Live upstream calls blocked on API credentials. |
| **Electricity generation mix** | Implemented and verified *(mock)* | Parsed honestly from Electricity Maps v3 `power-breakdown` and Official Indian Grid feed when present (distinguishes `MEASURED` vs `ESTIMATED` vs `UNAVAILABLE`; zero fabricated percentages). Live calls blocked on API keys. |
| **Renewable energy intelligence** | Implemented and verified *(mock + E2E)* | `renewable_snapshots` table (`V4`), `RenewableProvider` SPI, `RenewableDataService`, `GET /api/renewable/current`, web & Flutter UIs with `MEASURED`/`ESTIMATED`/`FORECAST`/`UNAVAILABLE` badges. Live upstream verification blocked on API keys. |
| **Weather intelligence** | Implemented and verified *(mock + E2E)* | `OpenWeatherMapAdapter` (`/data/2.5/weather` & `/forecast`, metric, UTC normalized, `appid` redacted), `weather_observations` table (`V4`), `WeatherDataService`, `/api/weather/current` & `/forecast`. Live calls blocked on `OPENWEATHERMAP_API_KEY`. |
| **GIS** | Implemented but not verified *(live sensors)* | `GisController` queries real `Sensor` / `SensorData` repos + `POST /api/gis/interpolate` calls Flask IDW; live markers require registered sensors + DB. |
| **AI prediction (`1h`/`6h`/`12h`/`24h`)** | Implemented and verified | 5 production RF artifacts (`sklearn 1.9.0`), validated 50/50 24h blend, Flask security/caching/error handling, `AiServiceClientTest` (`5/5` passed), cross-layer DTO parity verified. |
| **AI Prediction Planner / Recommendations** | Implemented and verified *(H2 E2E + unit)* | Flask `/api/recommendation` and Spring Boot `/api/prediction/recommendation` verified; `ScheduleController` now supports `POST/GET/PUT/DELETE /api/schedule` with ownership `403`, and Flutter `SchedulerScreen` persists/cancels/deletes via `ScheduleProvider` (no hardcoded schedules). |
| **Device management** | Implemented but not verified *(live DB)* | Backend `DeviceController` CRUD + ownership checks + `DeviceDTO.createdAt` + Flutter `DeviceRepository`/`DeviceProvider` (real API calls + persisted `toggleDevice`). Requires live PostgreSQL for end-to-end verification. |
| **IoT telemetry & provisioning** | Partially implemented | `mqtt_gateway.py` validation & `X-API-Key` HTTP forwarding verified (`3/3` fixture tests). ESP32 firmware hardened (`isnan`, checksums, TLS/auth, fail-safe OFF). Missing: per-device credential issuance/revocation, device-profile registry table, MQTT topic ACL automation, physical hardware verification. |
| **Notifications** | Implemented but not verified *(live DB)* | Backend `NotificationController` backed by `NotificationRepository` with ownership checks (mock list removed); Flutter wired. FCM/push delivery not configured. |
| **Reports** | Implemented and verified *(UI + contract)* | Backend `ReportController` / `ReportService` query DB (`404` when empty). Flutter `ReportsScreen` now binds strictly to real `ReportProvider` fields with honest empty/error states and PDF export derived solely from loaded `Report` (zero fabricated figures). |
| **User settings / profile** | Implemented and verified *(H2 E2E)* | `UserProfileController` (`GET/PUT /api/user/profile`, editable `name`/`phone`/`city` only; role escalation ignored) implemented and verified in E2E; Flutter `ProfileScreen` wired to real backend profile with guest-mode notice. |
| **Admin control center** | Partially implemented | Backend `AdminController` exposes `/api/admin/users`, `/cities`, `/sensors` (`ROLE_SYSTEM_ADMIN`). Milestone 2 added `/api/admin/providers/**` (enable/disable, set preferred, priority, encrypted credential update/clear via `PROVIDER_ENCRYPTION_KEY`, manual sync, sanitized audit logs) wired into `frontend/providers.js` and Flutter `AdminScreen`. Still missing: user/role CRUD, device profiles, carbon factor overrides, AI model version management UI. |
| **Real external providers (Electricity Maps / WattTime / Official India / OpenWeatherMap)** | Implemented; live verification blocked | Adapters, retry/timeout/rate-limit/cache/stale logic, AES-256-GCM credential encryption, health tracking, audit logging, and endpoints are complete and verified via mock-upstream JUnit (`9/9`) + E2E (`9/9`). Live API calls require real credentials (`ELECTRICITY_MAPS_API_KEY`, `WATTTIME_USERNAME`/`PASSWORD`, `INDIA_GRID_API_URL`, `OPENWEATHERMAP_API_KEY`). |
| **Database (`sql/schema.sql`, `V2`, `V3`, `V4` migrations)** | Implemented but not verified *(live PostgreSQL)* | 21 tables incl. `households`, `electricity_consumptions`, `provider_configs`, `provider_health`, `weather_observations`, `renewable_snapshots`, `provider_audit_logs`, plus nullable provenance columns on `carbon_intensity`. Verified in H2 PostgreSQL mode via JAR E2E runs; live PostgreSQL 16 execution remains blocked locally. |
| **CI & Deployment (`render.yaml`, Dockerfiles, GitHub Actions)** | Implemented but not verified *(Docker/Render)* | `carbonwise-backend-1.0.0.jar` packaged successfully via Maven; Docker builds blocked locally (Docker missing); external deployment not triggered. |

---

## 3. Git Divergence Note (2026-12-25)

- `origin/main` advanced to `ec55158` (`Merge pull request #8 from muhil-amuthan/arena/01a0b6c1-carbonwise-application`) containing 3 commits from `2026-09-18` (prior to `7bd6d24`).
- Inspecting `1e5cb52..origin/main` shows PR #8 introduced **simulated** device provisioning (`CONNECTING -> ONLINE`), 5-second timeouts, and README demo-credential guidance (`user123`, dummy Maps key) — which conflict with our production-hardening work.
- **Resolution status (2026-12-25):** Non-destructive merge commit `b9a794a` (`git merge -s ours origin/main`) was recorded locally preserving all hardened `main` commits without reintroducing simulated fallbacks or dummy credentials. Push to GitHub is intentionally paused until the current milestone work is reviewed and DNS connectivity / `GH007` are confirmed.
