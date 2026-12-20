# CarbonWise AI — Production-Readiness Audit Report (Updated Post Batch-1 Fixes)

**Audit Date:** 2026-12-20  
**Service Path:** `carbonwise-ai/`  
**Overall Verdict:** **IMPROVED, NOT YET FULLY PRODUCTION-READY** — All batch-1 API security, error-handling, input-validation, and CSV-caching fixes are implemented and verified (`60 passed`), but clean-venv wheel installation hit a transient PyPI timeout, Spring Boot `AiServiceClient` still sends incomplete GIS requests without timeouts/fallbacks, no production WSGI startup is wired, and no live grid/sensor feed is connected.

---

## 1. Status of All Audit Issues

| ID | Severity | Status | Area | Notes / Evidence |
| --- | :---: | :---: | --- | --- |
| **AUD-01** | **CRITICAL** | **PARTIAL** | Dependencies | Created minimal [requirements-runtime.txt](../requirements-runtime.txt) pinned to exact verified runtime versions (`Flask==3.0.3`, `flask-cors==5.0.0`, `numpy==2.4.6`, `pandas==3.0.3`, `scikit-learn==1.9.0`, `scipy==1.17.1`, `joblib==1.5.3`, `python-dateutil==2.9.0.post0`, `tzdata==2026.2`, `threadpoolctl==3.6.0`, plus `gunicorn==23.0.0; sys_platform != "win32"`). Verified all 5 production `.pkl` artifacts carry `_sklearn_version == "1.9.0"`. Clean venv **dependency resolution succeeded cleanly**; full wheel download timed out twice on `pandas-3.0.3` from `files.pythonhosted.org` (`ReadTimeoutError`). Original `requirements.txt` left untouched. |
| **AUD-02** | **HIGH** | **FIXED** | Security / CORS | Replaced wildcard `CORS(app)` in `api/app.py` with explicit allowlist matching existing repo configs only (`CorsConfig.java` + `frontend/`): anchored `http://localhost(:\d+)?`, `http://127.0.0.1(:\d+)?`, `https://carbonwise-application.onrender.com`, `https://carbonwise.in`, `https://<sub>.carbonwise.in`, `https://<sub>.app.github.dev`. Overridable via `ALLOWED_ORIGINS` (ignores `"*"`). Verified untrusted origins receive no `Access-Control-Allow-Origin` header. |
| **AUD-03** | **HIGH** | **FIXED** | Security / Errors | Added configurable `MAX_CONTENT_LENGTH` (default `1 MiB`, env `MAX_CONTENT_LENGTH_BYTES`), server-side `logging` (`carbonwise_ai.api`), and JSON error handlers for `400`, `404`, `405`, `413`, and `500`. Re-raised `werkzeug.exceptions.HTTPException` so `413` is never swallowed into `500`. Raw Python exception strings are no longer returned to clients on `500`. |
| **AUD-04** | **HIGH** | **OPEN** | Spring Boot Integration | Out of scope (no Spring Boot edits): `AiServiceClient.getSpatialInterpolation()` posts `{"grid_resolution": N}` without `sensor_data` (triggers HTTP `503`), and `RestTemplate` has no timeout or `503` fallback handler. |
| **AUD-05** | **HIGH** | **OPEN** | WSGI / Deployment | `api/app.py` `__main__` uses Flask's dev server (`debug=False`). `gunicorn 23.0.0` is pinned for Linux/Unix deployment (`gunicorn api.app:app`); Windows deployment requires installing `waitress`. |
| **AUD-06** | **MEDIUM** | **OPEN** | API / DTO Contract | `PredictionDTO.java` still declares `confidence` (replaced by `predictionStd`). `recommendationDetails` mixes snake_case (`best_hour`, `ev_charger`) with camelCase (`startTime`, top-level keys). |
| **AUD-07** | **MEDIUM** | **FIXED** | Validation Status Codes | `POST /api/gis/interpolate` returns HTTP **`400`** when `sensor_data` is not a list (preserves **`503`** for `[]`). `POST /api/recommendation` returns HTTP **`400`** when `prediction` is not a dict (preserves **`503`** for `{"data_points": []}`). |
| **AUD-08** | **MEDIUM** | **PARTIAL** | Latency / Threading | Implemented thread-safe `(st_mtime_ns, st_size)` caching of the latest 25-hour context in `prediction/predictor.py`, returning cloned dicts/lists so callers cannot mutate cached state. Eliminated CSV re-reads (huge gain on `1h`: **`-69.2%`**!). Remaining `~1.18 s` at `24h` is scikit-learn `RandomForestRegressor.predict()` tree traversal across 24 steps; models still carry `n_jobs=-1`. |
| **AUD-09** | **LOW** | **OPEN** | Artifact / Config Hygiene | `saved_models/random_forest_carbon.pkl` remains `65.03 MB` uncompressed (compressed direct models are `15.48–18.41 MB`). `utils/config.py` / `utils/data_loader.py` are unused; `api/app.py` now reads `AI_SERVER_HOST`, `AI_SERVER_PORT`, `ALLOWED_ORIGINS`, `MAX_CONTENT_LENGTH_BYTES`, and `LOG_LEVEL` directly from env. |
| **AUD-10** | **LOW** | **CLOSED (Expected)** | HTTP Method | `GET /api/gis/interpolate` is POST-only by design (matches Spring Boot) and now returns JSON `405` instead of HTML. |

---

## 2. Verified Runtime Dependency Versions (Python 3.12.10)

| Package | `requirements-runtime.txt` | Installed in Host Env | Verified Inside Model Artifacts |
| --- | :---: | :---: | --- |
| `Flask` | `3.0.3` | `3.0.3` | — |
| `flask-cors` | `5.0.0` | `5.0.0` | — |
| `numpy` | `2.4.6` | `2.4.6` | — |
| `pandas` | `3.0.3` | `3.0.3` | — |
| `scikit-learn` | `1.9.0` | `1.9.0` | `_sklearn_version == "1.9.0"` on all 5 `saved_models/*.pkl` |
| `scipy` | `1.17.1` | `1.17.1` | — |
| `joblib` | `1.5.3` | `1.5.3` | — |
| `python-dateutil` | `2.9.0.post0` | `2.9.0.post0` | — |
| `tzdata` | `2026.2` | `2026.2` | — |
| `threadpoolctl` | `3.6.0` | `3.6.0` | — |
| `gunicorn` | `23.0.0` *(non-Windows)* | `23.0.0` | — |

- Transitive versions resolved cleanly in clean venv dry-run: `Werkzeug 3.1.9`, `Jinja2 3.1.6`, `itsdangerous 2.2.0`, `click 8.5.1`, `blinker 1.9.0`, `narwhals 2.31.0`, `six 1.17.0`, `MarkupSafe 3.0.4`.
- **Unverified step:** Full isolated venv install could not finish downloading `pandas-3.0.3-cp312-cp312-win_amd64.whl` due to repeated `ReadTimeoutError` from `files.pythonhosted.org`; re-run `pip install -r requirements-runtime.txt` on a stable connection/CI runner before tagging a release.

---

## 3. Before / After Warm API Latency (Median of 5 Runs, Flask Test Client)

| Endpoint | Before (CSV re-read every call) | After (`(mtime_ns, size)` cache) | Δ Latency |
| --- | :---: | :---: | :---: |
| `GET /health` | `0.20 ms` | `0.23 ms` | `+0.03 ms` (noise) |
| `GET /api/prediction/1h` | `156.93 ms` | **`48.34 ms`** | **`-69.2%`** |
| `GET /api/prediction/6h` | `429.06 ms` | **`317.07 ms`** | **`-26.1%`** |
| `GET /api/prediction/12h` | `691.79 ms` | **`610.72 ms`** | **`-11.7%`** |
| `GET /api/prediction/24h` | `1,294.31 ms` | **`1,175.91 ms`** | **`-9.1%`** |
| `GET /api/recommendation?device=EV_CHARGER&hours=24` | `1,288.24 ms` | **`1,179.82 ms`** | **`-8.4%`** |

Prediction outputs for `1h`, `6h`, `12h`, and `24h` are **bit-for-bit identical** before and after caching (verified by `test_prediction_parity_after_caching`).

---

## 4. Files Modified / Added in Batch 1
- **Added:** `requirements-runtime.txt`
- **Modified:** `prediction/predictor.py` (thread-safe `(st_mtime_ns, st_size)` context cache with cloned return values; no algorithm/feature/blend changes)
- **Modified:** `api/app.py` (CORS allowlist, `MAX_CONTENT_LENGTH`, JSON error handlers for `400`/`404`/`405`/`413`/`500`, `HTTPException` re-raise, safe logging without leaking `str(e)`, `400` type checks on `sensor_data` and `prediction`)
- **Added:** `tests/test_production_fixes.py` (7 new automated tests covering model version match, CORS allowlist, JSON error handlers + `413` on all POST routes + `500` non-leakage, `400`-vs-`503` type checks, cache hit/isolation/invalidation, 16-thread cache safety, and prediction parity)
- **Updated:** `evaluation/production_readiness_audit.md` (this file)
- **Untouched:** `requirements.txt`, all `saved_models/*.pkl`, `datasets/*`, `training/*`, `recommendation/*`, `evaluation/backtest*`, Flutter, and Spring Boot.

---

## 5. Verification Results
```powershell
Set-Location "carbonwise-ai"; python -m pytest -v
```
**`60 passed in 57.47s`** (0 failures across all 9 test modules).

**Remaining blockers before production sign-off:**
1. Complete clean-venv / Docker build installing `requirements-runtime.txt` and running model-load smoke check in CI.
2. Deploy via `gunicorn` (Linux/Docker) or `waitress` (Windows), and confirm acceptable `24h` concurrency latency (`n_jobs=-1` contention check).
3. Update Spring Boot `AiServiceClient` with timeouts, `503` fallback handling, and DTO alignment (`predictionStd`, `forecastStrategy`).
4. Connect a real Tamil Nadu / live grid & weather feed (current predictions remain `isLive: false`, `gridScope: "IN_NATIONAL_GRID_PROXY"`).
