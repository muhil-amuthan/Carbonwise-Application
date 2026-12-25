# CarbonWise AI — Production-Readiness Audit Report (Batch 2 Update)

**Audit Date:** 2026-12-25  
**Scope:** `carbonwise-ai/` & Spring Boot (`carbonwise-backend/`) integration  
**Overall Verdict:** **AI SERVICE & SPRING BOOT CLIENT INTEGRATION VERIFIED (`61 passed` pytest, `36 passed` Maven); DOCKER & LIVE TELEMETRY REMAIN UNVERIFIED LOCALLY** — Batch 1 Flask hardening and Batch 2 Spring Boot ↔ Flask contract, timeout, error-handling, and DTO alignment are implemented and verified with unit/MockMvc/socket tests. ML models, datasets, prediction math, and Flutter files remain unchanged. Live grid/sensor feeds remain unconfigured (`isLive: false`, `gridScope: "IN_NATIONAL_GRID_PROXY"`).

---

## 1. Status of All Audit Issues

| ID | Severity | Status | Area | Notes / Evidence |
| --- | :---: | :---: | --- | --- |
| **AUD-01** | **CRITICAL** | **FIXED (Verified)** | Dependencies | Minimal [requirements-runtime.txt](../requirements-runtime.txt) pinned to exact verified runtime versions (`Flask==3.0.3`, `flask-cors==5.0.0`, `numpy==2.4.6`, `pandas==3.0.3`, `scikit-learn==1.9.0`, `scipy==1.17.1`, `joblib==1.5.3`, `python-dateutil==2.9.0.post0`, `tzdata==2026.2`, `threadpoolctl==3.6.0`, plus `gunicorn==23.0.0; sys_platform != "win32"`). Host test suite passes `61/61`. |
| **AUD-02** | **HIGH** | **FIXED (Verified)** | Security / CORS | Explicit CORS allowlist in `api/app.py` (no wildcard `*`). Invalid regex patterns in `ALLOWED_ORIGINS` are logged and skipped safely instead of crashing startup. |
| **AUD-03** | **HIGH** | **FIXED (Verified)** | Security / Errors | Configurable `MAX_CONTENT_LENGTH` (default 1 MiB) with safe integer env parsing (`_parse_positive_int_env`), structured server-side logging, JSON error handlers (`400`/`404`/`405`/`413`/`500`), `HTTPException` re-raise, zero exception-text leakage on `500`. |
| **AUD-04** | **HIGH** | **FIXED (Verified)** | Spring Boot Integration | Added `AiRestTemplateConfig` (`aiRestTemplate` bean using `${ai.connect-timeout-ms:5000}` and `${ai.read-timeout-ms:15000}` with positive validation) injected into `AiServiceClient`. `getSpatialInterpolation` validates finite geographic coordinates/intensity (never fabricating sensor points), posts `{"sensor_data": [...], "grid_resolution": N}` to `/api/gis/interpolate`, and handles empty input / HTTP `503` / timeouts / connection failures without crashing. `getPrediction` maps HTTP `400` -> `IllegalArgumentException` and `503`/timeouts/connection refused -> `AiServiceUnavailableException` (`503` via `GlobalExceptionHandler`); `getLiveStatus` and `getRecommendation` return structured `status: "unavailable"` payloads on `503`/I/O failures. Verified via `AiServiceClientTest` (13 tests including real `ServerSocket` read timeout & closed-port tests), `PredictionControllerTest` (3 tests), and `GisControllerTest` (3 tests). |
| **AUD-05** | **HIGH** | **IMPLEMENTED, NOT VERIFIED LOCALLY** | WSGI / Deployment | Production `carbonwise-ai/Dockerfile` (Python 3.12-slim, non-root user, `gunicorn --workers 1 --threads 2 --timeout 60`, `/health` `HEALTHCHECK`) and root `render.yaml` exist, but Docker is unavailable locally to build/run the container. |
| **AUD-06** | **MEDIUM** | **FIXED (Verified)** | API / DTO Contract | `PredictionDTO.DataPoint` maps `predictionStd` and marks `@Deprecated Double confidence` (remains `null`; never derived or fabricated). `CarbonRecommender.get_recommendation()` emits canonical camelCase keys (`bestChargingTime`, `bestApplianceTime`, `bestHour`, `evCharger`, `applianceWindow`, `estimatedCarbonSavingPercent`, `estimatedCarbonSavingGco2eqPerKwh`, `planningWindowHours`, `summary`) alongside preserved legacy snake_case keys. `PredictionDTO.RecommendationDetails` (`RecommendationWindow`, `BaselineInfo`) and `DeviceRecommendationDTO` bind camelCase cleanly while supporting snake_case `@JsonAlias` compatibility. `PredictionController` exposes `/1h`, `/6h`, `/12h`, `/24h`, `/live`, and typed `/recommendation` (`200` / `503`). |
| **AUD-07** | **MEDIUM** | **FIXED (Verified)** | Validation Status Codes | `POST /api/gis/interpolate` returns `400` for non-list `sensor_data` (`503` for `[]`); `POST /api/recommendation` returns `400` for non-dict `prediction` or non-string `device` (`503` for empty `data_points`); `POST /api/prediction/<h>h` returns `400` for non-dict JSON body (including arrays). Spring Boot `GisControllerTest` and `PredictionControllerTest` verify upstream/local `400` vs `503` status behavior. |
| **AUD-08** | **MEDIUM** | **PARTIAL** | Latency / Threading | Thread-safe `(st_mtime_ns, st_size)` cache with cloned contexts verified. Warm median API latencies previously measured: `1h: 44.5 ms`, `6h: 300.2 ms`, `12h: 654.3 ms`, `24h: 1,220.8 ms`, `recommendation (24h): 1,271.0 ms` (`n_jobs=-1` tree-pool overhead on single-row predictions). Existing `.pkl` models kept unchanged per change-control policy. |
| **AUD-09** | **LOW** | **PARTIAL** | Artifact / Config Hygiene | `utils/data_loader.py` updated with explicit `timeout=10`, `raise_for_status()`, and logging. `saved_models/random_forest_carbon.pkl` remains 65.03 MB uncompressed. |
| **AUD-10** | **LOW** | **CLOSED (Expected)** | HTTP Method | `GET /api/gis/interpolate` is POST-only by design and returns JSON `405`. |

---

## 2. Batch 2 Files Changed

### Spring Boot (`carbonwise-backend/`)
- `src/main/java/com/carbonwise/config/AiRestTemplateConfig.java` *(new)*
- `src/main/java/com/carbonwise/dto/DeviceRecommendationDTO.java` *(new)*
- `src/main/java/com/carbonwise/dto/PredictionDTO.java` *(updated)*
- `src/main/java/com/carbonwise/ai/AiServiceClient.java` *(updated)*
- `src/main/java/com/carbonwise/service/PredictionService.java` *(updated)*
- `src/main/java/com/carbonwise/controller/PredictionController.java` *(updated)*
- `src/test/java/com/carbonwise/ai/AiServiceClientTest.java` *(updated — 13 tests)*
- `src/test/java/com/carbonwise/controller/PredictionControllerTest.java` *(new — 3 tests)*
- `src/test/java/com/carbonwise/controller/GisControllerTest.java` *(new — 3 tests)*

### Flask AI (`carbonwise-ai/`)
- `recommendation/recommender.py` *(updated)*
- `tests/test_recommender.py` *(updated)*

---

## 3. Verification Results

### Flask AI Test Suite
```powershell
Set-Location "carbonwise-ai"; .\venv_runtime\Scripts\python.exe -m pytest -v
```
**`61 passed in 61.66s`** (0 failures across all 9 test modules).

### Spring Boot Test Suite
```powershell
Set-Location "carbonwise-backend"; & "C:\Tools\apache-maven-3.10.3\bin\mvn.cmd" -o test
```
**`Tests run: 36, Failures: 0, Errors: 0, Skipped: 0`** (`AiServiceClientTest`: 13, `GisControllerTest`: 3, `PredictionControllerTest`: 3, `SecurityUtilsTest`: 2, `AuthServiceTest`: 4, `CarbonCalculationServiceTest`: 4, `ElectricityConsumptionServiceTest`: 3, `HouseholdServiceTest`: 4).

---

## 4. Remaining Open Issues & Limitations

1. **Docker / WSGI Runtime (`AUD-05`):** Container build and `gunicorn` runtime were not executed locally (no Docker daemon).
2. **Model Artifact Size & Tree Threading (`AUD-08`, `AUD-09`):** Retained unchanged per ML model freeze (`random_forest_carbon.pkl` = 65.03 MB; `n_jobs=-1` latency overhead on concurrent CPU requests).
3. **Live Telemetry & Cross-Process E2E:** No live grid intensity API feed or live ESP32 MQTT stream is connected (`isLive: false`); live Flask + Spring Boot + PostgreSQL + Flutter end-to-end runtime execution remains outside mocked/unit scope.
