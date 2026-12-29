# CarbonWise · Forecasting grid carbon intensity

CarbonWise estimates how carbon-intensive electricity will be over the next 1, 6, 12 and 24 hours. A Flask service produces forecasts, a Spring Boot API connects them to household and device data, and a Flutter client displays the results.

[Evaluation report](carbonwise-ai/evaluation/rolling_origin_24h_summary.md) · [Run a forecast](#run-a-forecast) · [Architecture](ARCHITECTURE.md) · [API reference](API_DOCUMENTATION.md) · [Separate Streamlit calculator](https://github.com/muhil-amuthan/CarbonWise)

## Does the model beat a simple baseline?

A useful starting point for a 24-hour forecast is to assume tomorrow’s reading at this hour will match today’s. The [predictor](carbonwise-ai/prediction/predictor.py) averages that baseline with a random forest prediction, giving each a weight of 50%.

The [evaluation script](carbonwise-ai/evaluation/rolling_origin_24h.py) compares the blend with the baseline in two different tests. Lower mean absolute error (MAE) means the forecasts were closer to observed values on average.

| Test | Valid hourly forecasts | Windows with lower MAE | Windows with lower RMSE |
| --- | ---: | ---: | ---: |
| Saved model on held-out dates | 3,435 | 3 of 5 | 5 of 5 |
| Retraining on earlier data before each seasonal window | 9,591 | 4 of 5 | 4 of 5 |

The gains varied by season. From February to April 2026, the blend reduced MAE by 3.81%. From November 2025 to January 2026, it increased MAE by 2.43%. The [full results](carbonwise-ai/evaluation/rolling_origin_24h_summary.md) include excluded hours and per-window scores. The two tests cover overlapping dates.

## What the numbers represent

- **Grid scope** — The [dataset](carbonwise-ai/datasets/data_sources.md) pairs India’s national generation mix with ERA5 weather for Chennai. Results are a national proxy in g CO₂e/kWh. They cannot establish local Tamil Nadu grid intensity.
- **Data freshness** — The forecasting service uses historical inputs by default. With no live feed, `/api/prediction/live` returns HTTP 503 and `/health` reports `liveDataAvailable: false`.
- **Hardware** — Gateway tests use fixtures. Actual sensor readings require connected equipment and a configured broker.

## Run a forecast

The Python service can run on its own. Start with Python 3.12 and a trusted checkout of the [saved models](carbonwise-ai/saved_models/README.md). The commands below use a macOS or Linux shell.

```bash
git clone https://github.com/muhil-amuthan/Carbonwise-Application.git
cd Carbonwise-Application/carbonwise-ai
python3.12 -m venv .venv
source .venv/bin/activate
python -m pip install -r requirements-runtime.txt
AI_SERVER_HOST=127.0.0.1 python -m api.app
```

In a second terminal, check model readiness and request a forecast.

```bash
curl http://127.0.0.1:5000/health
curl http://127.0.0.1:5000/api/prediction/24h
```

If the health check returns 503, check the saved artifacts and the pinned versions in [requirements-runtime.txt](carbonwise-ai/requirements-runtime.txt). The 1-hour forecast uses recursive prediction, the 6- and 12-hour forecasts use direct models, and the 24-hour forecast uses the blend above.

## Connect the application

Start each set of commands at the repository root. Review [.env.example](.env.example) for configuration names. Keep credentials out of version control.

### PostgreSQL and Spring Boot

Use PostgreSQL 15+, Java 17 and Maven. The example creates a fresh local database on port 5432. For an existing database, review the [migrations](carbonwise-backend/sql/migrations/) and apply only those it needs.

```bash
createdb -p 5432 carbonwise
psql -p 5432 -d carbonwise -f carbonwise-backend/sql/schema.sql
```

Set `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` in your shell for a database user with access to that schema. The following example generates a temporary JWT signing key for local development. Use a stable private value in a deployed environment.

```bash
cd carbonwise-backend
export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/carbonwise
export JWT_SECRET="$(openssl rand -base64 48)"
export AI_SERVER_URL=http://127.0.0.1:5000
mvn test
mvn spring-boot:run
```

The API listens on port 8080 by default. The explicit datasource URL above overrides the port in [application.yml](carbonwise-backend/src/main/resources/application.yml).

### Flutter client

Use the Flutter version pinned in [CI](.github/workflows/ci.yml) and the Android SDK. For map tiles, provide `MAPS_API_KEY` through the environment or `carbonwise-mobile/android/local.properties`.

```bash
cd carbonwise-mobile
flutter pub get
flutter analyze --no-fatal-infos
flutter test
```

For an APK, set `API_BASE_URL` to the reachable HTTPS address of your backend including `/api`, then run `flutter build apk --release --dart-define=API_BASE_URL="$API_BASE_URL"` from the mobile folder.

### Forecast and gateway tests

With the Python environment from the forecast example activated, run these checks from the repository root.

```bash
python -m pip install pytest requests
(cd carbonwise-ai && python -m pytest -v)
python -m pytest -v carbonwise-iot/tests/test_gateway_contract.py
```

For the physical gateway, install `paho-mqtt` and `requests` on the Raspberry Pi. Configure `MQTT_*`, `BACKEND_API_URL` and `IOT_API_KEY` before running the [gateway](carbonwise-iot/gateway/mqtt_gateway.py). The [IoT directory](carbonwise-iot/) contains the ESP32 firmware and gateway tests.

## Deployment and reference

- [Deployment guide](DEPLOYMENT.md) · [Render blueprint](render.yaml) · [Database schema](DATABASE_SCHEMA.md)
- [Readiness report](FINAL_PROJECT_READINESS_REPORT.md) · [AI service audit](carbonwise-ai/evaluation/production_readiness_audit.md)
- [Static web dashboard](frontend/) · [Mobile client](carbonwise-mobile/) · [Spring Boot backend](carbonwise-backend/)

On a memory-constrained host, start with one Gunicorn worker (`WEB_CONCURRENCY=1`). Multiple workers each load their own model artifacts.

[Muhil Amuthan M](https://github.com/muhil-amuthan) · [Portfolio](https://muhil-dev.vercel.app/) · [MIT license](LICENSE)
