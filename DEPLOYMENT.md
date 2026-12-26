# CarbonWise – Deployment Guide

## Target Production Architecture

```text
Flutter Android App (APK)
        │  HTTPS (JWT)
        ▼
Spring Boot Backend (Render Docker Web Service)
   ├── Render PostgreSQL (managed PostgreSQL 15+)
   ├── Python Flask AI Service (Render Docker Web Service, Gunicorn)
   └── Optional MQTT Broker (TLS 8883) ◄── Raspberry Pi Gateway ◄── ESP32 Nodes
```

A Render Blueprint is provided at [render.yaml](render.yaml). Do **not** deploy without reviewing secrets in the Render dashboard.

---

## 1. Render PostgreSQL

1. Provision a PostgreSQL instance on Render (`carbonwise-postgres`).
2. Apply the idempotent schema before starting the backend with `SPRING_JPA_DDL_AUTO=validate`:
   ```bash
   psql "<RENDER_EXTERNAL_DB_URL>" -f carbonwise-backend/sql/schema.sql
   ```
   For existing databases, apply only incremental scripts in `carbonwise-backend/sql/migrations/` — never drop or reset tables.
3. Convert Render's connection string (`postgresql://host:5432/db`) to JDBC format for Spring Boot:
   ```
   SPRING_DATASOURCE_URL=jdbc:postgresql://<host>:<port>/<db>?sslmode=require
   ```
4. Enable scheduled backups / PITR in Render PostgreSQL settings.

---

## 2. Python Flask AI Service (`carbonwise-ai/`) — Render

- **Dockerfile:** [carbonwise-ai/Dockerfile](carbonwise-ai/Dockerfile)
- **Dependencies:** `requirements-runtime.txt` (pinned, verified on Python 3.12 against all 5 `saved_models/*.pkl` artifacts)
- **WSGI Startup Command:**
  ```bash
  gunicorn --bind 0.0.0.0:${PORT:-5000} --workers ${WEB_CONCURRENCY:-1} --threads ${GUNICORN_THREADS:-2} --timeout 60 --access-logfile - --error-logfile - api.app:app
  ```
- **Health Check:** `GET /health`
- **Memory Requirement:** Measured peak RSS is **~445 MB** with 1 worker and all 5 RF models loaded. Use **at least 1 GB RAM** (`starter`/`standard` plan recommended). Do **not** set `WEB_CONCURRENCY > 1` on 512 MB instances.
- **Environment Variables:** `PORT`, `WEB_CONCURRENCY=1`, `GUNICORN_THREADS=2`, `LOG_LEVEL=INFO`, `MAX_CONTENT_LENGTH_BYTES=1048576`, `ALLOWED_ORIGINS` (explicit comma-separated origins, no `*`).

---

## 3. Spring Boot Backend (`carbonwise-backend/`) — Render

- **Dockerfile:** [carbonwise-backend/Dockerfile](carbonwise-backend/Dockerfile) (runs `mvn -B clean package` including unit tests, runs as non-root user, includes `curl` healthcheck)
- **Health Check:** `GET /health` (checks DB `SELECT 1` + AI `/health`)
- **Required Environment Variables:**
  - `SPRING_PROFILES_ACTIVE=prod`
  - `SPRING_DATASOURCE_URL=jdbc:postgresql://...`
  - `SPRING_DATASOURCE_USERNAME`
  - `SPRING_DATASOURCE_PASSWORD`
  - `SPRING_JPA_DDL_AUTO=validate`
  - `JWT_SECRET` (cryptographically random, ≥ 32 bytes / 256 bits)
  - `AI_SERVER_URL=https://<your-ai-service>.onrender.com` (or Render internal URL)
  - `AI_CONNECT_TIMEOUT_MS=5000`
  - `AI_READ_TIMEOUT_MS=20000`
  - `IOT_API_KEY` (required in production for `/api/sensor/data` ingestion)
  - `MQTT_ENABLED=false` (set `true` only once a TLS MQTT broker is provisioned)
  - `CORS_ALLOWED_ORIGIN_PATTERNS`

---

## 4. Flutter Android APK (`carbonwise-mobile/`)

1. Pass production backend URL via `--dart-define` (defaults to Render HTTPS URL; no localhost in production):
   ```bash
   cd carbonwise-mobile
   flutter pub get
   flutter build apk --release --dart-define=API_BASE_URL=https://<your-backend>.onrender.com/api
   ```
2. Provide Google Maps key at build time via `MAPS_API_KEY` env var or `carbonwise-mobile/android/local.properties` (`MAPS_API_KEY=...`).
3. For Play Store distribution, create a release keystore and gitignored `carbonwise-mobile/android/key.properties` (`keyAlias`, `keyPassword`, `storeFile`, `storePassword`), then build an AAB:
   ```bash
   flutter build appbundle --release --dart-define=API_BASE_URL=https://<your-backend>.onrender.com/api
   ```
   Without `key.properties`, Gradle falls back to debug signing (for CI/testing only).

---

## 5. Static Web Frontend (`frontend/`) — Optional Vercel Deployment

The static dashboard lives under `frontend/` (`index.html`, `app.js`, `styles.css`, `engine.js`, `industrial-ui.js`, `industrial.css`). If deployed to Vercel, set the root directory to `frontend`, update `API_BASE` in `frontend/app.js` to your deployed Spring Boot URL, and add the Vercel origin to `ALLOWED_ORIGINS` (Flask) and `CORS_ALLOWED_ORIGIN_PATTERNS` (Spring Boot).

---

## 6. IoT Hardware & MQTT Broker

- Use **TLS port 8883** with `allow_anonymous false` and per-device credentials.
- Supply ESP32 WiFi/MQTT credentials via gitignored `secrets.h`.
- Run `carbonwise-iot/gateway/mqtt_gateway.py` with `MQTT_*`, `BACKEND_API_URL`, and `IOT_API_KEY` environment variables.


## Firebase Authentication and account types

Use the existing Firebase project on the **Spark** plan. Email/password and Google
sign-in are supported in the web application; Android uses the shared
email/password API. Set the following in Render's backend environment (not Git):

- `FIREBASE_WEB_API_KEY`: Firebase client API key from the registered web application.
- `FIREBASE_PROJECT_ID`: Firebase project ID.
- `FIREBASE_APP_ID`: Firebase web app identifier.
- `FIREBASE_AUTH_REQUIRED=true`: production refuses local password authentication if Firebase is missing.

The production Vercel domain must be authorized in Firebase Authentication settings
and permitted by backend CORS. Do not enable paid phone/SMS or Apple developer
services on a no-cost deployment. Existing non-Firebase accounts are not silently
linked; migrate them explicitly after verifying identity. Apply
`carbonwise-backend/sql/migrations/V5__firebase_account_profiles.sql` where the
canonical baseline SQL has already been deployed. Consumers and industries have
dedicated profile tables keyed by the application's account ID; individual users
only have the common user record. No self-registered account is an administrator.
A Firebase-authenticated account gets an application session only after the
server verifies Firebase's response. Google web sign-in requires a browser
popup and onboarding details for a new account.

The Render free database is temporary; check the expiry date and plan a backup
before expiry. Free web services may sleep and cold-start. Do not switch to paid
services without explicit user approval.
