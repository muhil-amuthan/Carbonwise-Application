# CarbonWise — Deployment Guide & Manual Validation Checklist

> **Do NOT deploy to live infrastructure or commit secrets without explicit approval.**

## 1. Deployment Order
1. **PostgreSQL 16 (Render PostgreSQL / Managed DB)**
2. **Flask AI Service (`carbonwise-ai/` on Render Docker)**
3. **Spring Boot Core Backend (`carbonwise-backend/` on Render Docker)**
4. **MQTT Broker (Managed TLS Mosquitto / HiveMQ Cloud — optional)**
5. **Web Frontend (`frontend/` static SPA on Vercel)**
6. **Flutter Android APK (`carbonwise-mobile/` via GitHub Actions `build_apk.yml` or local SDK 36)**

---

## 2. Service-by-Service Configuration

### A. PostgreSQL 16
- Create database `carbonwise`, user `carbonwise_app`, require SSL (`sslmode=require`).
- Apply `carbonwise-backend/sql/schema.sql` (fresh DB) or `V2__constraints_and_indexes.sql`, `V3__households_and_electricity.sql`, `V4__data_providers.sql` (existing DB).
- See [`POSTGRESQL_SETUP.md`](POSTGRESQL_SETUP.md).

### B. Flask AI Service (Render)
- **Root dir:** `carbonwise-ai` | **Runtime:** Docker (`./Dockerfile`)
- **Recommended plan:** Starter/Standard (>= 1 GB RAM; measured ~445 MB RSS with 1 Gunicorn worker and 5 RF models).
- **Health check:** `GET /health`
- **Env vars:** `PORT=5000`, `WEB_CONCURRENCY=1`, `GUNICORN_THREADS=2`, `LOG_LEVEL=INFO`, `ALLOWED_ORIGINS`, `MAX_CONTENT_LENGTH_BYTES=1048576`.
- **Start command (in Dockerfile):** `gunicorn --bind 0.0.0.0:${PORT:-5000} --workers 1 --threads 2 --timeout 60 api.app:app`

### C. Spring Boot Core Backend (Render)
- **Root dir:** `carbonwise-backend` | **Runtime:** Docker (`./Dockerfile`)
- **Health check:** `GET /health` (checks DB + AI reachability)
- **Required env vars:** `PORT=8080`, `SPRING_PROFILES_ACTIVE=prod`, `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_JPA_DDL_AUTO=validate`, `JWT_SECRET` (>= 32 random bytes), `AI_SERVER_URL`, `IOT_API_KEY` (**mandatory in prod — fails closed if missing**), `CORS_ALLOWED_ORIGIN_PATTERNS`.
- **Optional external providers:** `PROVIDER_SYNC_ENABLED`, `PROVIDER_ENCRYPTION_KEY` (>= 32 chars), `ELECTRICITY_MAPS_ENABLED`/`API_KEY`, `WATTTIME_ENABLED`/`USERNAME`/`PASSWORD`, `INDIA_GRID_ENABLED`/`API_URL`/`API_KEY`, `OPENWEATHERMAP_ENABLED`/`API_KEY`.

### D. MQTT Broker (Optional TLS)
- Use `carbonwise-iot/mosquitto/mosquitto.conf` (anonymous access disabled) + `acl.example` (per-device topic isolation).
- Enable TLS 1.3 (`ssl://` / port `8883`) in production and set `MQTT_ENABLED=true`, `MQTT_BROKER`, `MQTT_USERNAME`, `MQTT_PASSWORD`.

### E. Web Frontend (Vercel)
- **Note:** `frontend/` is a static HTML/CSS/JS SPA (no bundler/React build step).
- **Root Directory:** `frontend` | **Framework Preset:** `Other` | **Build Command:** *(empty)* | **Output Directory:** `.`
- Set `window.API_BASE_URL` (pointing to your Render Spring Boot URL) before `app.js`/`households.js`/`providers.js` load, and add the Vercel origin to `CORS_ALLOWED_ORIGIN_PATTERNS` on Spring Boot and `ALLOWED_ORIGINS` on Flask.

### F. Flutter Android Release Build
- Requires Android SDK `platforms;android-36`, JDK 21, `MAPS_API_KEY`, and optional `android/key.properties`.
- Build command:
  ```bash
  flutter build apk --release --dart-define=API_BASE_URL=https://<your-render-backend>/api
  ```
- Automated build: trigger `.github/workflows/build_apk.yml` on GitHub Actions.

---

## 3. Manual Browser & Device Validation Checklist

*(Automated E2E tests ran against packaged JAR + live Flask AI + H2; interactive browser/device walkthrough remains pending.)*

- [ ] **Web Authentication:** Register consumer account, log out, log in with wrong password (`401`), log in validly, confirm `mock-*` demo mode never pretends household writes succeed.
- [ ] **Household CRUD:** Create India household (verify `IN_NATIONAL_GRID_PROXY`), create non-India household (verify `UNSUPPORTED`), edit primary flag, delete household (cascade confirmation).
- [ ] **Map Location Picker:** Search address via Nominatim, drag Leaflet marker, verify lat/lng update; test manual coordinate fallback with GPS denied.
- [ ] **Electricity & Carbon Calculator:** Submit `DAILY` kWh, submit `MONTHLY` meter-derived entry (`meterReading - previousMeterReading`), re-submit same period (expect `409`), confirm `MEASURED`/`ESTIMATED`/`PREDICTED`/`UNAVAILABLE` badges and formula display.
- [ ] **Providers & Admin:** Open Data Providers view, confirm secret-free `/api/providers/status`, verify `CONSUMER` cannot access admin controls (`403`), verify `SYSTEM_ADMIN` can toggle/prefer/sync providers.
- [ ] **Flutter Mobile:** Sign in → Households (map picker + reading entry) → Grid/Weather/Renewables → Scheduler (create, cancel, delete persisted schedule) → Reports (verify honest empty state when no DB report exists; export real PDF when present) → Profile (edit name/phone/city → reload app to verify persistence) → Admin (confirm `Users`/`Cities`/`Sensors` viewer obeys `SYSTEM_ADMIN` gate).
