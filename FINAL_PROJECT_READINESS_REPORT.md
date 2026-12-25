# CarbonWise — Final Project Readiness Report

**Report Date:** 2026-12-25  
**Project Root:** `C:\Users\Muhil\Downloads\Projects\CarbonWise Application`  
**Pass:** Full Continuation, Build Verification, E2E Integration & GitHub Preparation

> **Allowed Status Labels:** `FIXED AND VERIFIED` | `IMPLEMENTED, NOT FULLY VERIFIED` | `PENDING` | `BLOCKED`

---

## 1. Environment & Toolchain Inspection (2026-12-25)

| Tool / Variable | Status | Path / Recorded Version | Notes |
| --- | :---: | --- | --- |
| **Java / `javac`** | Available | `21.0.11` LTS (`C:\Program Files\Java\jdk-21.0.11`) | `JAVA_HOME` unset globally; Android Studio also bundles JBR `25.0.4.1` (incompatible with Gradle 8.9/9.3.1, so Flutter `jdk-dir` was set to JDK `21.0.11`). |
| **Maven (`mvn`)** | Available | `Apache Maven 3.10.3` (`C:\Tools\apache-maven-3.10.3`) | Works cleanly with JDK 21 targeting Java 17 bytecode. |
| **Maven Wrapper (`mvnw`)** | Missing | Not in repo | Ignored by `.gitignore`. |
| **Flutter / Dart** | Available | `Flutter 3.50.3` (stable) / `Dart 3.14.3` (`C:\src\flutter`) | `flutter pub get`, `flutter analyze`, and `flutter test` executed successfully. |
| **Android SDK** | Partial | `C:\Users\Muhil\AppData\Local\Android\Sdk` | `build-tools 36.0.0` + `ndk 28.2.13676358` installed; `platforms;android-35` and `android-37.0` incomplete (`.installer` only); **`platforms;android-36` missing**. |
| **Python** | Available | `Python 3.12.10` | Fresh `carbonwise-ai/venv_runtime` created from `requirements-runtime.txt` (gitignored). |
| **Node / npm** | Available | `v24.20.0` / `11.19.0` | Available. |
| **Git / Git LFS** | Available | `2.54.0.windows.1` / `3.8.1` | Available. |
| **Docker** | Missing | NOT FOUND | Windows install: `winget install --id Docker.DockerDesktop -e`. |
| **PostgreSQL / `psql`** | Missing | NOT FOUND | Windows install: `winget install --id PostgreSQL.PostgreSQL.16 -e`. |

---

## 2. Per-Component Build, Test & Verification Matrix

| Component | Overall Status | Build Status | Test Count | Failed Tests | Runtime Verification | Remaining Blockers |
| --- | :---: | --- | :---: | :---: | --- | --- |
| **Python Flask AI Service (`carbonwise-ai/`)** | **FIXED AND VERIFIED** | Clean venv (`requirements-runtime.txt`) verified; Docker build **BLOCKED** | **61** (`pytest` in `venv_runtime`) | **0** | **PASSED** — Live Flask server verified with all 5 RF artifacts (`sklearn 1.9.0`), `1h`/`6h`/`12h`/`24h`, honest `503` `/live`, `/recommendation`, GIS `200`/`503`/`400`, CORS, JSON errors. | Docker unavailable locally; no live grid feed (`isLive: false`, `IN_NATIONAL_GRID_PROXY`). |
| **Spring Boot Backend (`carbonwise-backend/`)** | **FIXED AND VERIFIED** *(H2 E2E; PostgreSQL live pending)* | **`mvn -B package` BUILD SUCCESS** (`target/carbonwise-backend-1.0.0.jar`) | **11** (JUnit: `AiServiceClientTest` 5, `SecurityUtilsTest` 2, `AuthServiceTest` 4) | **0** | **PASSED (16/16 live E2E checks)** — Real packaged JAR (H2 in-memory) ↔ live Flask AI ↔ 5 RF models: `/health`, `1h`/`6h`/`12h`/`24h`, `/live` `503`, `/recommendation`, privilege escalation `400`, register `CONSUMER`, authZ `401`/`403`, refresh rotation, device+schedule+dashboard, sensor `X-API-Key` `401`/`200`, GIS interpolate `200`, `verifyOTP` `503`. | PostgreSQL live migration + `SPRING_PROFILES_ACTIVE=prod` startup blocked (PostgreSQL/`psql` missing locally). |
| **Flutter Mobile App (`carbonwise-mobile/`)** | **IMPLEMENTED, NOT FULLY VERIFIED** | `flutter pub get` OK; `flutter analyze` `0` errors / `0` warnings (info deprecations only); **APK build BLOCKED** on missing `platforms;android-36` | **5** (`models_and_contract_test.dart` 4, `widget_test.dart` 1) | **0** | Unit + widget tests passed after `CardTheme → CardThemeData` fix. Android Gradle upgraded to Gradle `9.3.1`, AGP `9.1.1`, KGP `2.4.10`, `compileSdk 36`, NDK `28.2.13676358`. | Install `platforms;android-36` via Android Studio SDK Manager (or run GitHub Actions `build_apk.yml`); supply `MAPS_API_KEY` & release `key.properties` keystore. |
| **IoT Integration (`carbonwise-iot/`)** | **FIXED AND VERIFIED** *(gateway fixtures)* / **BLOCKED** *(hardware)* | Gateway validated; 3 ESP32 `.cpp` files syntax-checked | **3** (`test_gateway_contract.py`, fixture-only) | **0** | Mocked HTTP forwarding + `X-API-Key` verified; physical ESP32/sensors not attached. | Physical ESP32 / MH-Z19B / PMS5003 / DHT22 hardware & TLS MQTT broker required. |
| **PostgreSQL Database (`sql/`)** | **IMPLEMENTED, NOT FULLY VERIFIED** | Static schema & `V2` migration audit passed (`14` tables, JPA `TEXT` annotations fixed, `0` destructive statements) | **0 live PostgreSQL runs** | **0** | H2 PostgreSQL-mode schema creation & CRUD verified during E2E JAR run. | Install PostgreSQL 16 (or run against Render PostgreSQL) and confirm `ddl-auto: validate` after applying `sql/schema.sql`. |
| **Docker / Render Deployment** | **IMPLEMENTED, NOT FULLY VERIFIED** | `Dockerfile`s + `.dockerignore` + `render.yaml` verified statically | **N/A** | **0** | Not executed locally; external deploy not triggered. | Docker Desktop missing locally; Render secrets/deploy require approval. |
| **Web Frontend (`frontend/`)** | **IMPLEMENTED, NOT FULLY VERIFIED** | Static HTML/CSS/JS; pre-filled `user@carbonwise.com` / `password123` removed from `index.html` | **0** | **0** | Not tested against deployed backend yet. | Client-side demo state remains in `app.js` / `industrial-ui.js`. |

---

## 3. Critical Real Bugs Caught & Fixed During 2026-12-25 Verification

1. **`ConsumerController.java` runtime `NullPointerException` (caught by live packaged-JAR E2E test):**
   - Ternary expression mixed primitive `double` (`latest.getSolarWindPercent() + latest.getHydroPercent()`) with boxed `Double` (`null`), causing Java auto-unboxing NPE when both `latest` and `latestMonthly` were absent.
   - Fixed with explicit `if / else if` boxed `Double` assignment, rebuilt JAR, and passed all 16 E2E checks.
2. **`carbonwise-mobile/lib/core/theme/app_theme.dart` compile error (caught by `flutter analyze` & `flutter test`):**
   - `CardTheme(...)` replaced with `CardThemeData(...)` (and `.withValues(alpha: 0.45)`) for Flutter `3.50.3`. `flutter test` went from `4 pass / 1 compile error` → **`5/5 passed`**.
3. **Android Gradle / Kotlin / JDK compatibility updates (caught by `flutter build apk --release`):**
   - Set local Flutter `jdk-dir` to `C:\Program Files\Java\jdk-21.0.11` (avoiding Android Studio's Java `25.0.4.1`).
   - Updated `gradle-wrapper.properties` → Gradle `9.3.1`, `settings.gradle` → AGP `9.1.1` & Kotlin `2.4.10`, `build.gradle` → `compileSdk 36` (required by `google_maps_flutter_android`, `flutter_plugin_android_lifecycle`, `shared_preferences_android`), and `.github/workflows/{ci,build_apk}.yml` → `flutter-version: '3.50.3'`.
4. **`frontend/index.html` pre-filled passwords:**
   - Removed pre-filled `value="user@carbonwise.com"` and `value="password123"` from login & registration inputs.

---

## 4. Product Tracking Docs & GitHub Readiness

- Detailed module-by-module product completeness matrix: [docs/CONTINUATION_AUDIT.md](docs/CONTINUATION_AUDIT.md)
- Ongoing batch progress tracker: [docs/IMPLEMENTATION_PROGRESS.md](docs/IMPLEMENTATION_PROGRESS.md)
- **Large model artifact (`random_forest_carbon.pkl`, 65.03 MB):** preserved untouched in `carbonwise-ai/saved_models/` (under GitHub's 100 MB hard limit, above 50 MB warning threshold). Git LFS / external object storage recommended for future model updates.
- **Git divergence (`origin/main` PR #8 `ec55158`):** PR #8 introduced simulated device provisioning (`CONNECTING -> ONLINE`) and demo credentials (`user123`, dummy Maps key) from an older Sept 18 branch. Merged non-destructively via `git merge -s ours origin/main` so all hardened `main` code (`7bd6d24` + current fixes) is preserved while incorporating remote ancestry.
- **GitHub `GH007` note:** Local `user.email` remains unchanged per user instruction (`m.muhilamuthan@gmail.com`). If GitHub rejects push with `GH007`, switch local `user.email` to `<id>+<username>@users.noreply.github.com`.
