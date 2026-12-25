# CarbonWise AI — Production-Readiness Audit Report (Updated Final Pass)

**Audit Date:** 2026-12-20  
**Service Path:** `carbonwise-ai/`  
**Overall Verdict:** **AI SERVICE HARDENED & VERIFIED (`61 passed`); FULL STACK BLOCKED ON MISSING LOCAL MAVEN/FLUTTER/POSTGRES/HARDWARE** — All batch-1 and final-pass Flask security, error handling, env parsing, validation, caching, Dockerfile (`gunicorn`), and Spring Boot client alignment edits are complete. Local Python verification passed completely (`61/61` AI tests + `3/3` IoT gateway fixture tests). Live grid/sensor feeds remain unconfigured (`isLive: false`, `gridScope: "IN_NATIONAL_GRID_PROXY"`).

---

## 1. Status of All Audit Issues

| ID | Severity | Status | Area | Notes / Evidence |
| --- | :---: | :---: | --- | --- |
| **AUD-01** | **CRITICAL** | **FIXED (Verified)** | Dependencies | Minimal [requirements-runtime.txt](../requirements-runtime.txt) pinned to exact verified runtime versions (`Flask==3.0.3`, `flask-cors==5.0.0`, `numpy==2.4.6`, `pandas==3.0.3`, `scikit-learn==1.9.0`, `scipy==1.17.1`, `joblib==1.5.3`, `python-dateutil==2.9.0.post0`, `tzdata==2026.2`, `threadpoolctl==3.6.0`, plus `gunicorn==23.0.0; sys_platform != "win32"`). Clean venv verified previously on Python 3.12.10; host test suite passes `61/61`. |
| **AUD-02** | **HIGH** | **FIXED (Verified)** | Security / CORS | Explicit CORS allowlist in `api/app.py` (no wildcard `*`). Invalid regex patterns in `ALLOWED_ORIGINS` are now logged and skipped safely instead of crashing startup. |
| **AUD-03** | **HIGH** | **FIXED (Verified)** | Security / Errors | Configurable `MAX_CONTENT_LENGTH` (default 1 MiB) with safe integer env parsing (`_parse_positive_int_env`), structured server-side logging, JSON error handlers (`400`/`404`/`405`/`413`/`500`), `HTTPException` re-raise, zero exception-text leakage on `500`. |
| **AUD-04** | **HIGH** | **IMPLEMENTED, NOT FULLY VERIFIED** | Spring Boot Integration | Updated `AiServiceClient.java` with configurable connect/read timeouts, `sensor_data` + `grid_resolution` GIS POST contract, `/1h`, `/live`, and `/recommendation` methods, and `AiServiceUnavailableException` (`503`) handling — removed fabricated `PredictionService` fallback. **Blocked locally:** Maven (`mvn`) is not installed on this workstation to execute `mvn test`. |
| **AUD-05** | **HIGH** | **IMPLEMENTED, NOT FULLY VERIFIED** | WSGI / Deployment | Added production `carbonwise-ai/Dockerfile` (Python 3.12-slim, non-root user, `gunicorn --workers 1 --threads 2 --timeout 60`, `/health` `HEALTHCHECK`) and root `render.yaml`. **Blocked locally:** Docker is not installed on this workstation to build/run the container. |
| **AUD-06** | **MEDIUM** | **IMPLEMENTED, NOT FULLY VERIFIED** | API / DTO Contract | Aligned `PredictionDTO.java` (and Flutter `prediction_model.dart`) with actual Flask fields (`predictionStd`, `forecastStrategy`, `horizonHours`, `isRecursive`, `modelArtifact`, `weatherSource`, `blendWeights`, `directModelPrediction`, `persistencePrediction`, `blendedPrediction`, `referenceTimestamp`, `dataSource`, `isLive`, `gridScope`, `recommendationStatus`, `baselineIntensity`, `baselineMethod`, `estimatedCarbonSavingPercent`, `recommendationDetails`). Kept existing keys for backward compatibility. |
| **AUD-07** | **MEDIUM** | **FIXED (Verified)** | Validation Status Codes | `POST /api/gis/interpolate` returns `400` for non-list `sensor_data` (`503` for `[]`); `POST /api/recommendation` returns `400` for non-dict `prediction` or non-string `device` (`503` for empty `data_points`); `POST /api/prediction/<h>h` returns `400` for non-dict JSON body (including arrays). |
| **AUD-08** | **MEDIUM** | **PARTIAL** | Latency / Threading | Thread-safe `(st_mtime_ns, st_size)` cache with cloned contexts verified. Measured median warm latencies: `1h: 44.5 ms`, `6h: 300.2 ms`, `12h: 654.3 ms`, `24h: 1,220.8 ms`, `recommendation (24h): 1,271.0 ms`. Profiling revealed `24x model.predict(X)` spends `753.0 ms` (vs. `236.3 ms` tree-by-tree) due to `n_jobs=-1` thread-pool overhead on single-row predictions. Models remain untouched per change-control policy. |
| **AUD-09** | **LOW** | **PARTIAL** | Artifact / Config Hygiene | `utils/data_loader.py` updated with explicit `timeout=10`, `raise_for_status()`, and logging. `saved_models/random_forest_carbon.pkl` remains 65.03 MB uncompressed; Git LFS / external object storage migration strategy documented without rewriting history. |
| **AUD-10** | **LOW** | **CLOSED (Expected)** | HTTP Method | `GET /api/gis/interpolate` is POST-only by design and returns JSON `405`. |

---

## 2. Measured Performance & Resource Usage (Python 3.12.10, Windows)

- **Startup / 5-model load time:** `6.06 s`
- **Process RSS / Peak memory:** `17.1 MB` baseline → `400.6 MB` after load → `418.6 MB` post-bench (`444.5 MB` peak)
- **Warm median API latency (5 runs, Flask test client):**
  - `GET /health`: `0.22 ms` (range `0.19–0.35 ms`)
  - `GET /api/prediction/1h`: `44.51 ms` (range `38.82–45.53 ms`)
  - `GET /api/prediction/6h`: `300.17 ms` (range `289.63–362.98 ms`)
  - `GET /api/prediction/12h`: `654.25 ms` (range `611.88–690.14 ms`)
  - `GET /api/prediction/24h`: `1,220.75 ms` (range `1,194.45–1,422.77 ms`)
  - `GET /api/recommendation?device=EV_CHARGER&hours=24`: `1,271.02 ms` (range `1,151.36–1,906.21 ms`)
- **4 concurrent `24h` requests:** wall time `4,608.2 ms` (all HTTP `200`, individual `4,486.9–4,604.7 ms`; serialized by GIL + `n_jobs=-1`).
- **Deployment implication:** Use `--workers 1 --threads 2` on 512 MB instances (tight headroom); prefer **>= 1 GB RAM** (`starter`/`standard` plan) for production stability.

---

## 3. Verification Results

```powershell
Set-Location "carbonwise-ai"; python -m pytest -v
```
**`61 passed in 67.46s`** (0 failures across all 9 test modules).

See root [FINAL_PROJECT_READINESS_REPORT.md](../../FINAL_PROJECT_READINESS_REPORT.md) for the complete cross-stack audit across Spring Boot, Flutter, IoT, PostgreSQL, Deployment, Security, and GitHub readiness.
