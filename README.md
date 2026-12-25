# CarbonWise – AI Carbon Intelligence Platform

> Multi-service carbon-intelligence platform combining a **Flutter** mobile app, **Spring Boot** REST API, **Python Flask + Random Forest** AI microservice, **PostgreSQL** database, and **ESP32 / Raspberry Pi MQTT** IoT firmware.

---

## Project Links

- **Live Demo:** Not publicly deployed yet. Follow local setup instructions below or deploy via [render.yaml](render.yaml).
- **Source Code:** [GitHub Repository](https://github.com/muhil-amuthan/Carbonwise-Application)
- **Final Readiness Report:** [FINAL_PROJECT_READINESS_REPORT.md](FINAL_PROJECT_READINESS_REPORT.md)

---

## Scientific Scope & Data Honesty

- **No live grid feed is configured** by default (`isLive: false`). `GET /api/prediction/live` honestly returns HTTP `503`.
- **ML Forecast Proxy Scope:** The trained Random Forest models forecast carbon intensity (`gCO₂eq/kWh`) using the **All-India National Grid real-time SCADA generation mix** (`gridScope: "IN_NATIONAL_GRID_PROXY"`) paired with **Chennai ERA5 reanalysis weather** (13.11°N, 80.25°E). These are **not Tamil Nadu-only grid meter measurements**.
- **Validated 24-Hour Blend:** `24h` forecasts use a fixed 50/50 blend (`0.5 * direct_24h_prediction + 0.5 * current_intensity`), `6h`/`12h` use direct RF models, and `1h` uses recursive RF (see [carbonwise-ai/evaluation/rolling_origin_24h_summary.md](carbonwise-ai/evaluation/rolling_origin_24h_summary.md)).
- **IoT Telemetry:** No physical ESP32 hardware is connected in CI; APIs return empty/unavailable states when no recent readings exist rather than fabricated readings.

---

## Architecture Overview

```text
Flutter Mobile App (Android APK)
        │  HTTPS (JWT)
        ▼
Spring Boot 3 API (carbonwise-backend, Render)
   ├── PostgreSQL 15+ (Render PostgreSQL)
   ├── Flask AI Service (carbonwise-ai, Render / Gunicorn, 5 RF models)
   └── Optional MQTT Broker (TLS 8883) ◄── Raspberry Pi Gateway ◄── ESP32 Sensor / Relay Nodes
```

---

## Repository Structure

| Path | Description |
| --- | --- |
| `carbonwise-ai/` | Python 3.12 Flask ML inference service, 5 production RF artifacts, backtests, datasets, `Dockerfile` |
| `carbonwise-backend/` | Java 17 / Spring Boot 3.2.2 REST API, JWT security, JPA/PostgreSQL, SQL schema & migrations, `Dockerfile` |
| `carbonwise-mobile/` | Flutter 3.24+ Android mobile application (`--dart-define=API_BASE_URL=...`) |
| `carbonwise-iot/` | ESP32 firmware (`sensor_node.cpp`, `smart_plug_controller.cpp`, `ev_charger_controller.cpp`), Raspberry Pi `mqtt_gateway.py`, contract tests |
| `frontend/` | Static web dashboard (Vanilla HTML/CSS/JS) |
| `.github/workflows/` | `ci.yml` (Python + IoT + Maven + Flutter checks) and `build_apk.yml` (Release APK build) |
| `render.yaml` | Render Blueprint for PostgreSQL + AI service + Spring Boot backend |
| `.env.example` | Environment variable template (no real secrets) |

---

## Quick Start (Clean Machine)

### 1. Environment Variables
Copy `.env.example` to `.env` and fill in your local values (never commit `.env`).
Generate a 256-bit+ `JWT_SECRET`, e.g.:
```bash
openssl rand -base64 48
```

### 2. Database (PostgreSQL 15+)
```bash
createdb carbonwise
psql -d carbonwise -f carbonwise-backend/sql/schema.sql
# For existing databases, run incremental migration instead:
# psql -d carbonwise -f carbonwise-backend/sql/migrations/V2__constraints_and_indexes.sql
```

### 3. Python Flask AI Service (`carbonwise-ai/`)
```bash
cd carbonwise-ai
python -m venv venv
# Linux/macOS: source venv/bin/activate
# Windows PowerShell: .\venv\Scripts\Activate.ps1
pip install -r requirements-runtime.txt
# Development server:
python api/app.py
# Production WSGI (Linux/Docker):
# gunicorn --bind 0.0.0.0:5000 --workers 1 --threads 2 --timeout 60 api.app:app
```
Verify:
```bash
curl http://127.0.0.1:5000/health
curl http://127.0.0.1:5000/api/prediction/24h
```
Run tests:
```bash
pip install pytest
python -m pytest -v
```

### 4. Spring Boot Backend (`carbonwise-backend/`)
Requires Java 17+ and Maven 3.9+.
```bash
cd carbonwise-backend
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/carbonwise
export SPRING_DATASOURCE_USERNAME=postgres
export SPRING_DATASOURCE_PASSWORD=<your-local-password>
export JWT_SECRET=<min-32-char-random-secret>
export AI_SERVER_URL=http://127.0.0.1:5000
mvn test
mvn spring-boot:run
```
Verify: `curl http://127.0.0.1:8080/health`

### 5. Flutter Mobile App (`carbonwise-mobile/`)
Requires Flutter 3.24.x and Android SDK.
```bash
cd carbonwise-mobile
flutter pub get
flutter analyze
flutter test
# Build release APK pointing to your deployed backend:
flutter build apk --release --dart-define=API_BASE_URL=https://carbonwise-application.onrender.com/api
```
Pass Google Maps API key via `MAPS_API_KEY` env var or `carbonwise-mobile/android/local.properties` (`MAPS_API_KEY=...`).

### 6. IoT Gateway Contract Tests (`carbonwise-iot/`)
```bash
python -m pytest -v carbonwise-iot/tests/test_gateway_contract.py
```
For physical Raspberry Pi deployment, install `paho-mqtt` and `requests`, set `MQTT_*`, `BACKEND_API_URL`, and `IOT_API_KEY` env vars, then run `python carbonwise-iot/gateway/mqtt_gateway.py`.

---

## Troubleshooting

- **Maven `No plugin found for prefix 'spring-boot'`:** Always run Maven inside `carbonwise-backend/`.
- **Spring Boot fails at startup with `JWT_SECRET must be configured`:** Export `JWT_SECRET` (≥ 32 UTF-8 bytes).
- **AI service returns `503` on `/api/prediction/live`:** Expected behavior — no live grid feed is configured. Use `/api/prediction/{1,6,12,24}h`.
- **AI service OOM on 512 MB container:** Keep `WEB_CONCURRENCY=1` (peak RSS ~445 MB with all 5 RF models loaded).
- **Flutter map shows blank tiles:** Supply a valid Android Maps SDK key via `MAPS_API_KEY`.
- **GitHub `GH007` email privacy rejection:** Configure Git with your GitHub noreply email (`git config user.email "<id>+<username>@users.noreply.github.com"`).

---

## Documentation Index

- [FINAL_PROJECT_READINESS_REPORT.md](FINAL_PROJECT_READINESS_REPORT.md)
- [ARCHITECTURE.md](ARCHITECTURE.md)
- [API_DOCUMENTATION.md](API_DOCUMENTATION.md)
- [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md)
- [DEPLOYMENT.md](DEPLOYMENT.md)
- [carbonwise-ai/evaluation/production_readiness_audit.md](carbonwise-ai/evaluation/production_readiness_audit.md)
- [carbonwise-ai/datasets/data_sources.md](carbonwise-ai/datasets/data_sources.md)
- [carbonwise-ai/saved_models/README.md](carbonwise-ai/saved_models/README.md)

## License

MIT License — see [LICENSE](LICENSE).
