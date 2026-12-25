# CarbonWise — Implementation Progress Tracker

**Last Updated:** 2026-12-25

## Completed & Verified Work
- **AI Service (`carbonwise-ai/`):** Security hardening (CORS allowlist, `MAX_CONTENT_LENGTH`, safe env parsing, JSON errors), thread-safe `(mtime_ns, size)` dataset cache, `data_loader.py` timeouts/logging, `Dockerfile` (`gunicorn`), `.dockerignore`. **Verified 2026-12-25 in clean `venv_runtime`: `61/61` pytest passed in `78.15s`**. All 5 `.pkl` artifacts, datasets, and validated 50/50 24h blend preserved untouched.
- **Spring Boot Backend (`carbonwise-backend/`):** AI client timeouts/`sensor_data`/`503`/DTO alignment, JWT access/refresh hardening, consumer-only registration, OTP `503` guard, `UserDTO` admin protection, `SecurityUtils` IDOR enforcement, `HealthController`, `application-prod.yml`, `application-test.yml`, Hibernate 6 `TEXT` column annotations, **`ConsumerController` ternary auto-unboxing `NullPointerException` fixed**, `Dockerfile` + `.dockerignore`. **Verified 2026-12-25 with Maven 3.10.3 + JDK 21: `11/11` JUnit tests passed, `target/carbonwise-backend-1.0.0.jar` packaged (`BUILD SUCCESS`), and all `16/16` live JAR ↔ Flask E2E integration checks passed**.
- **Flutter Mobile (`carbonwise-mobile/`):** Removed fabricated live/forecast fallbacks, connected `DashboardScreen` & `PredictionScreen` to real providers with proxy/sample disclosures, cleared pre-filled auth passwords, restricted signup to `CONSUMER`, parameterized `API_BASE_URL` and `${MAPS_API_KEY}`, added optional `key.properties` signing, fixed **`CardTheme` → `CardThemeData`**, upgraded Android build configs to **Gradle `9.3.1`, AGP `9.1.1`, Kotlin `2.4.10`, `compileSdk 36`**, updated CI workflows to Flutter `3.50.3`. **Verified 2026-12-25 with Flutter 3.50.3 / Dart 3.14.3: `flutter pub get` OK, `flutter analyze` 0 errors / 0 warnings, `flutter test` `5/5` passed**.
- **IoT (`carbonwise-iot/`):** Hardened ESP32 firmware (`isnan()`, MH-Z19B checksum, PMS5003 compile-time gate, TLS/auth MQTT, device-scoped JSON relay, fail-safe OFF) and rewrote `mqtt_gateway.py` with validation + `X-API-Key` HTTP forwarding. **Verified 2026-12-25: `3/3` fixture contract tests passed in `0.24s`**.
- **Frontend (`frontend/`):** Removed pre-filled login/registration passwords from `frontend/index.html`.
- **Database / Deployment / Docs:** Hardened `sql/schema.sql`, added `V2__constraints_and_indexes.sql`, `render.yaml`, `.env.example`, `.github/workflows/ci.yml`, `docs/CONTINUATION_AUDIT.md`, `docs/IMPLEMENTATION_PROGRESS.md`, `FINAL_PROJECT_READINESS_REPORT.md`, and updated root docs + `.gitignore`.

## Remaining Work (Next Recommended Tasks)
1. **Install `platforms;android-36`** via Android Studio SDK Manager (or run GitHub Actions `build_apk.yml`) and complete release APK verification.
2. **Household & Location Persistence:** Add `Household` entity/migration/controller (map-picked `latitude`/`longitude`, electricity consumption entries, `CarbonCalculator` endpoint) and wire into Flutter & web frontend.
3. **Real External Provider Adapters:** Add configurable provider clients for Electricity Maps, WattTime, and OpenWeatherMap with caching, freshness metadata, and admin health monitoring.
4. **Wire Remaining Flutter Screens to Backend:** `SchedulerScreen` → `/api/schedule`, `ReportsScreen` → `ReportProvider`, `ProfileScreen` → `PUT /api/user/profile`, `AdminScreen` → `/api/admin/*`.
5. **Device Provisioning & Revocation:** Device-profile table, per-device hashed API token issuance/revocation, last-seen health tracking, MQTT ACL automation.
6. **Verify Docker & Live PostgreSQL:** Install Docker Desktop and PostgreSQL 16, build both images, execute `sql/schema.sql` + `V2` migration, and confirm `SPRING_PROFILES_ACTIVE=prod` startup with `ddl-auto: validate`.

## Blockers
- Android `platforms;android-36` missing locally (APK build stopped at `:app:l8DexDesugarLibRelease`).
- Docker Desktop & PostgreSQL/`psql` not installed locally.
- No live provider API keys, physical ESP32 hardware, or TLS MQTT broker.
- GitHub push depends on stable connection to `github.com` (previous fetch saw `Recv failure: Connection was reset`) and `GH007` email-privacy setting.
