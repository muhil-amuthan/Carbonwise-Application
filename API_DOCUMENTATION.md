# CarbonWise – REST API Documentation

## Base URLs

- **Spring Boot Backend:** `https://carbonwise-application.onrender.com` (dev: `http://localhost:8080`)
- **Python Flask AI Service:** internal / configured via `AI_SERVER_URL` (dev: `http://localhost:5000`)

## Authentication

Protected endpoints require a JWT **access** token:
```http
Authorization: Bearer <access_token>
```
Refresh tokens (`type: "refresh"`) are only accepted at `POST /api/auth/refresh` and rotate both access and refresh tokens.

---

## 1. Health Checks

- **`GET /health`** & **`GET /api/health`** (Spring Boot, public) — checks DB (`SELECT 1`) and AI `/health`. Returns `200` (`healthy`/`degraded`) or `503` (`unhealthy`).
- **`GET /health`** (Flask AI, public) — returns `modelLoaded`, `datasetAvailable`, `modelType`, `featureCount`, `directHorizonsLoaded`, `liveDataAvailable: false`.

---

## 2. Authentication (`/api/auth/*`, public)

- **`POST /api/auth/register`** — registers a **`CONSUMER`** account only (`CITY_ADMIN` / `SYSTEM_ADMIN` rejected with `400`). Password minimum length: **8 characters**.
- **`POST /api/auth/login`** — returns `{ token, refreshToken, userId, role, user }`.
- **`POST /api/auth/refresh`** — validates refresh token (`type: "refresh"`), rotates and returns `{ token, refreshToken, userId, role, user }`.
- **`POST /api/auth/verifyOTP`** — returns `503` (`OTP verification service is not configured in this environment`).
- **`POST /api/auth/forgotPassword`** — returns `503` (`Password reset email delivery is not configured in this environment`).

---

## 3. Prediction & Recommendation (`/api/prediction/*`, public read)

- **`GET /api/prediction/1h`** — recursive RF forecast (1 step).
- **`GET /api/prediction/6h`** — direct RF 6h horizon model + recursive steps.
- **`GET /api/prediction/12h`** — direct RF 12h horizon model + recursive steps.
- **`GET /api/prediction/24h`** — validated 50/50 blend at step 24 (`0.5 * direct_24h + 0.5 * current_intensity`).
- **`GET /api/prediction/live`** — returns **`503`** (`isLive: false`) honestly when no live grid feed is configured.
- **`GET /api/prediction/recommendation?device=EV_CHARGER&hours=24`** — proxies Flask recommendation engine.

Flask response fields (preserved in Spring Boot `PredictionDTO`):
```json
{
  "id": "pred_24h_...",
  "predictedAt": "...",
  "referenceTimestamp": "...",
  "dataSource": "historical_dataset",
  "isLive": false,
  "gridScope": "IN_NATIONAL_GRID_PROXY",
  "weatherAssumedConstant": true,
  "modelType": "RandomForestRegressor",
  "directHorizonsUsed": [6, 12, 24],
  "dataPoints": [
    {
      "time": "...",
      "predictedIntensity": 709.82,
      "horizonHours": 24,
      "isRecursive": false,
      "forecastStrategy": "direct_persistence_blend",
      "modelArtifact": "random_forest_carbon_24h.pkl",
      "weatherSource": "observed_at_origin",
      "predictionStd": 10.45,
      "blendWeights": { "direct": 0.5, "persistence": 0.5 },
      "directModelPrediction": 703.26,
      "persistencePrediction": 716.38,
      "blendedPrediction": 709.82
    }
  ],
  "bestChargingTime": "...",
  "bestApplianceTime": "...",
  "recommendation": "...",
  "recommendationStatus": "ok",
  "baselineIntensity": 640.0,
  "baselineMethod": "window_average",
  "estimatedCarbonSavingPercent": 15.2,
  "recommendationDetails": { ... }
}
```
Upstream AI failure or timeout returns HTTP **`503`** (`{ status: 503, error: "Service Unavailable", isLive: false, message }`) — never fabricated windows.

---

## 4. Consumer (`/api/consumer/*`)

- **`GET /api/consumer/dashboard`** *(JWT required, owner/admin only)* — queries real DB records, active devices, optional monthly report, and 24h forecast windows (`null` when unavailable).
- **`GET /api/consumer/carbon/live`** *(public)* — latest DB `carbon_intensity` row or **`503`** (`isLive: false`) when none exists.
- **`GET /api/consumer/carbon/history?days=30`** *(public, `1 <= days <= 365`)* — DB history rows.

---

## 5. Devices, Schedules, Reports, Notifications (JWT required, owner/admin enforced)

- **`GET/POST /api/device`**, **`PUT/DELETE /api/device/{id}`** — `DeviceDTO` now includes `createdAt`. Allowed types: `SMART_PLUG`, `EV_CHARGER`, `AIR_CONDITIONER`, `WASHING_MACHINE`, `WATER_HEATER`.
- **`GET/POST /api/schedule`** — validates device ownership, ISO-8601 `startTime`/`endTime`, and `endTime > startTime`.
- **`GET /api/reports/{daily|weekly|monthly}`** — returns `404` when no report exists for the user.
- **`GET /api/notifications`**, **`PUT /api/notifications/{id}/read`** — backed by `NotificationRepository` (no mock list).

---

## 6. Sensors & GIS

- **`POST /api/sensor/data`** — requires `X-API-Key` header matching `IOT_API_KEY` when configured. Validates `sensorId` and finite numeric ranges (`co2: [0,50000]`, `pm25/pm10: [0,2000]`, `temperature: [-50,85]`, `humidity: [0,100]`).
- **`GET /api/sensor/live`** — returns readings from the last 30 minutes (`[]` when none).
- **`GET /api/gis/sensors`** *(public)* — real DB sensors with `ONLINE` vs `NO_RECENT_DATA` status (`null` telemetry when no reading exists).
- **`GET /api/gis/heatmap/carbon`** *(public)* — real fresh sensor points (`[]` when none).
- **`GET /api/gis/risk-zones`** *(public)* — computed strictly from fresh readings (`CO2 > 1000 ppm` or `PM2.5 > 60 ug/m3`).
- **`POST /api/gis/interpolate`** *(JWT required on Spring Boot; POST-only on Flask)* — body `{ "grid_resolution": 12, "sensor_data": [{ "latitude": ..., "longitude": ..., "intensity": ... }] }`. Returns `400` on invalid types, `503` when `sensor_data` is empty, `405` on GET.

---

## 7. Admin (`/api/admin/*`, `ROLE_SYSTEM_ADMIN` only)

- **`GET /api/admin/users`** — returns `List<UserDTO>` (**never** exposes `password` hashes).
- **`GET /api/admin/cities`**, **`GET /api/admin/sensors`**.
