# CarbonWise — Continuation Audit

**Audit Date:** 2026-12-25  
**Repository:** `https://github.com/muhil-amuthan/Carbonwise-Application`  
**Local Branch:** `main` (`7bd6d24`, ahead 1 / behind 4 vs. `origin/main` commit `ec55158` PR #8)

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
| **Household management** | Missing | No `Household` entity, repository, controller, table, or Flutter household CRUD screen exists yet (current data model is user-scoped: `users -> devices / schedules / reports`). |
| **Map-based location selection (user home pin)** | Partially implemented | GIS map displays sensor markers/layers (`maps_screen.dart`, `GisController`), but interactive home-location selection persisted to a household profile is missing. |
| **Energy monitoring (electricity consumption input)** | Partially implemented | `reports` / `carbon_history` tables exist in `schema.sql`, and devices carry `powerRating`, but manual household electricity consumption entry & ingestion API are missing. |
| **Carbon calculator** | Partially implemented | `CarbonCalculator.java` provides unit helpers (`calculateCarbonFootprint`, `calculateSavingsPercentage`, `getCarbonStatus`), but is not exposed as a household calculation workflow/endpoint. |
| **Grid intelligence** | Partially implemented | Honest national-grid proxy forecasts (`IN_NATIONAL_GRID_PROXY`) via Flask + Spring Boot `/api/prediction/*`; no live grid API feed configured (`isLive: false`, `/live` returns `503`). |
| **Electricity generation mix** | Partially implemented | Historical datasets exist in `carbonwise-ai/datasets/`; `carbon_intensity` table and `CarbonDTO` exist, but live ingestion is unconfigured. |
| **Renewable energy intelligence** | Partially implemented | `renewable_data` table exists in `schema.sql`; no ingestion service/controller wired. |
| **Weather intelligence** | Partially implemented | ERA5 historical Chennai weather is embedded in training/seed dataset; no live OpenWeatherMap adapter or credentials configured. |
| **GIS** | Implemented but not verified *(live sensors)* | `GisController` queries real `Sensor` / `SensorData` repos + `POST /api/gis/interpolate` calls Flask IDW; live markers require registered sensors + DB. |
| **AI prediction (`1h`/`6h`/`12h`/`24h`)** | Implemented and verified | 5 production RF artifacts (`sklearn 1.9.0`), validated 50/50 24h blend, Flask security/caching/error handling, `AiServiceClientTest` (`5/5` passed), cross-layer DTO parity verified. |
| **AI Prediction Planner / Recommendations** | Partially implemented | Flask `/api/recommendation` and Spring Boot `/api/prediction/recommendation` implemented and verified; `PredictionScreen` displays real forecast windows, while Flutter `SchedulerScreen` still holds local `_schedules` instead of persisting via `POST /api/schedule`. |
| **Device management** | Implemented but not verified *(live DB)* | Backend `DeviceController` CRUD + ownership checks + `DeviceDTO.createdAt` + Flutter `DeviceRepository`/`DeviceProvider` (real API calls + persisted `toggleDevice`). Requires live PostgreSQL for end-to-end verification. |
| **IoT telemetry & provisioning** | Partially implemented | `mqtt_gateway.py` validation & `X-API-Key` HTTP forwarding verified (`3/3` fixture tests). ESP32 firmware hardened (`isnan`, checksums, TLS/auth, fail-safe OFF). Missing: per-device credential issuance/revocation, device-profile registry table, MQTT topic ACL automation, physical hardware verification. |
| **Notifications** | Implemented but not verified *(live DB)* | Backend `NotificationController` backed by `NotificationRepository` with ownership checks (mock list removed); Flutter wired. FCM/push delivery not configured. |
| **Reports** | Partially implemented | Backend `ReportController` / `ReportService` query DB (`404` when empty). Flutter `ReportsScreen` calls `fetchAllReports()` and generates local PDF, but UI summary still needs binding to live `ReportProvider` fields when backend reports exist. |
| **User settings / profile** | Partially implemented | `ProfileScreen` UI exists with local edit state; backend profile update endpoint (`PUT /api/user/profile`) is missing. |
| **Admin control center** | Partially implemented | Backend `AdminController` exposes `/api/admin/users` (`UserDTO`, no hashes), `/cities`, `/sensors` (`ROLE_SYSTEM_ADMIN`). Missing: management APIs for API providers/credentials, grid regions, device profiles, carbon factors, AI model versions, refresh intervals, audit logs; Flutter `AdminScreen` is UI tiles only. |
| **Real external providers (Electricity Maps / WattTime / OpenWeatherMap)** | Blocked by external dependency | No credentials (`ELECTRICITY_MAPS_API_KEY`, `WATTTIME_USERNAME`, `OPENWEATHER_API_KEY`) or live adapters implemented yet. |
| **Database (`sql/schema.sql` & `V2` migration)** | Implemented but not verified *(live DB)* | 14 tables, CHECK bounds, FK, composite indexes, JPA `@Column(columnDefinition = "TEXT")` fixed. Live execution blocked by missing PostgreSQL / `psql`. |
| **CI & Deployment (`render.yaml`, Dockerfiles, GitHub Actions)** | Implemented but not verified *(Docker/Render)* | `carbonwise-backend-1.0.0.jar` packaged successfully via Maven; Docker builds blocked locally (Docker missing); external deployment not triggered. |

---

## 3. Git Divergence Note (2026-12-25)

- `origin/main` advanced to `ec55158` (`Merge pull request #8 from muhil-amuthan/arena/01a0b6c1-carbonwise-application`) containing 3 commits from `2026-09-18` (prior to `7bd6d24`).
- Inspecting `1e5cb52..origin/main` shows PR #8 introduced **simulated** device provisioning (`CONNECTING -> ONLINE`), 5-second timeouts, and README demo-credential guidance (`user123`, dummy Maps key) — which conflict with our production-hardening work.
- **Resolution plan (non-destructive):** preserve all `main` commits (`7bd6d24` + current hardened working tree), merge `origin/main` safely with `git merge -s ours origin/main` (recording ancestry without discarding any local work or reintroducing simulated fallbacks/dummy credentials), and push cleanly (if Git LFS / `GH007` / auth permit).
