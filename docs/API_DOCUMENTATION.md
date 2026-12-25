# CarbonWise — Household, Electricity & Carbon Calculator API Documentation

For legacy authentication, predictions, devices, schedules, sensors, GIS, reports, notifications, and admin endpoints, see the root [`API_DOCUMENTATION.md`](../API_DOCUMENTATION.md).

**Formula (shared across Backend, Web, and Flutter):**
```text
Emissions (kgCO2e) = Consumption (kWh) * Carbon intensity (gCO2e/kWh) / 1000
```

**Honesty & Scope Rules:**
- GPS coordinates identify the electricity-grid region only (`IN_NATIONAL_GRID_PROXY` or `UNSUPPORTED`) and **never** infer electricity consumption.
- `IN_NATIONAL_GRID_PROXY` uses the All-India National Grid proxy (historical DB rows or RF forecast proxy; **not** Tamil Nadu-only live telemetry).
- Missing or unsupported regional intensity never produces fabricated values; the API returns `classification: "UNAVAILABLE"` with `carbonIntensityGco2ePerKwh: null` and `emissionKgCo2e: null`.

---

## 1. Public Grid Regions

### `GET /api/carbon/regions`
Public endpoint (no JWT required). Returns supported grid regions and data-source honesty metadata.

**Response (`200 OK`):**
```json
[
  {
    "code": "IN_NATIONAL_GRID_PROXY",
    "label": "All-India National Grid Proxy",
    "supported": true,
    "dataSource": "DATABASE_CARBON_INTENSITY / AI_RF_FORECAST_PROXY",
    "isLive": false,
    "note": "Uses All-India National Grid proxy (no Tamil Nadu-only live feed connected)..."
  },
  {
    "code": "UNSUPPORTED",
    "label": "Unsupported Grid Region",
    "supported": false,
    "dataSource": "NONE",
    "isLive": false,
    "note": "No supported grid carbon-intensity provider is configured for this location..."
  }
]
```

---

## 2. Households (JWT Required, Tenant-Isolated)

All `/api/households/**` endpoints require `Authorization: Bearer <jwt>`. Attempting to read, modify, or delete another user's household returns **`403 Forbidden`**. Unauthenticated requests return **`401 Unauthorized`**.

| Method | Path | Success | Errors | Description |
| --- | --- | :---: | :---: | --- |
| `POST` | `/api/households` | `201` | `400`, `401` | Create household; auto-resolves `gridRegion` and manages single `isPrimary` flag |
| `GET` | `/api/households` | `200` | `401`, `403` | List authenticated user's households (optional `?userId=` for admins only) |
| `GET` | `/api/households/{id}` | `200` | `401`, `403`, `404` | Get household details |
| `PUT` | `/api/households/{id}` | `200` | `400`, `401`, `403`, `404` | Update household fields, coordinates, and `isPrimary` |
| `DELETE` | `/api/households/{id}` | `204` | `401`, `403`, `404` | Delete household and cascade-delete linked electricity readings |

**Create / Update Request Body:**
```json
{
  "name": "Chennai Home",
  "address": "Adyar",
  "city": "Chennai",
  "state": "Tamil Nadu",
  "country": "India",
  "latitude": 13.0067,
  "longitude": 80.2573,
  "locationSource": "MAP_PIN",
  "meterNumber": "TN-12345",
  "occupants": 4,
  "areaSqm": 120.0,
  "isPrimary": true
}
```

**Validation (`400 Bad Request`):**
- `name` required (max 120 chars).
- `latitude` and `longitude` must be supplied together or omitted together; bounds `lat ∈ [-90, 90]`, `lng ∈ [-180, 180]`, finite only.
- `occupants` (if supplied) must be positive integer; `areaSqm` (if supplied) must be finite and `> 0`.
- `locationSource`: `MANUAL` | `MAP_PIN` | `GPS`.

---

## 3. Electricity Consumption (JWT Required, Tenant-Isolated)

| Method | Path | Success | Errors | Description |
| --- | --- | :---: | :---: | --- |
| `POST` | `/api/households/{id}/electricity` | `201` | `400`, `401`, `403`, `404`, `409` | Record `DAILY` or `MONTHLY` electricity entry and return calculated `emission` |
| `GET` | `/api/households/{id}/electricity` | `200` | `401`, `403`, `404` | List consumption history (optional `?entryType=DAILY\|MONTHLY`) |
| `DELETE` | `/api/households/{id}/electricity/{entryId}` | `204` | `401`, `403`, `404` | Delete a consumption reading owned by the household |
| `GET` | `/api/households/{id}/emissions` | `200` | `401`, `403`, `404` | Return aggregated household emissions summary with per-entry classifications |

**Create Reading Request Body:**
```json
{
  "entryType": "MONTHLY",
  "consumptionKwh": null,
  "previousMeterReading": 1000.0,
  "meterReading": 1250.5,
  "periodStart": "2026-11-01T00:00:00",
  "periodEnd": "2026-11-30T23:59:00",
  "readingSource": "SMART_METER",
  "meterId": "SM-01",
  "notes": "Optional note"
}
```
- If `consumptionKwh` is omitted, it is derived from `meterReading - previousMeterReading`.
- `entryType`: `DAILY` | `MONTHLY`.
- `readingSource`: `MANUAL` | `SMART_METER`.
- `periodEnd` must be strictly after `periodStart`; negative/non-finite readings return `400`.
- Duplicate `(household_id, entry_type, period_start, period_end)` returns **`409 Conflict`**.

---

## 4. Standalone Carbon Calculator (JWT Required)

### `POST /api/carbon/calculate`
Calculates emissions for a single kWh amount without creating a household electricity record.

**Request Body:**
```json
{
  "householdId": "optional-uuid",
  "consumptionKwh": 50.0,
  "periodStart": "2026-12-01T00:00:00",
  "periodEnd": "2026-12-01T23:59:00",
  "carbonIntensityGco2ePerKwh": 700.0,
  "region": "UNSUPPORTED"
}
```
- If `householdId` is provided, ownership is enforced (`403` for non-owners) and the household's `gridRegion` is used.
- `carbonIntensityGco2ePerKwh` (optional): always tagged `classification: "ESTIMATED"`, `intensitySource: "USER_SUPPLIED"`, `isLive: false`.

### Classification Priority

| Classification | Meaning | `isLive` |
| --- | --- | :---: |
| `MEASURED` | Matched recorded `carbon_intensity` rows inside `[periodStart, periodEnd]` | `true` only if timestamp ≤ 60 min from now |
| `ESTIMATED` | Nearest recorded `carbon_intensity` row outside window, or `USER_SUPPLIED` factor | `false` |
| `PREDICTED` | Flask Random Forest 1h forecast proxy (`IN_NATIONAL_GRID_PROXY` only, cached once per summary) | `false` |
| `UNAVAILABLE` | Unsupported region or no DB/AI data available (`emissionKgCo2e: null`) | `false` |


---

## 5. External Real-World Data Providers (Milestone 2)

Public read endpoints return honest `503 Service Unavailable` with `classification: "UNAVAILABLE"` and `null` metric values when no upstream provider is enabled/configured and no DB/cache fallback exists. Rate-limited callers receive `429 Too Many Requests`.

| Method | Path | Auth | Success / Errors | Description |
| --- | --- | :---: | :---: | --- |
| `GET` | `/api/grid/current?region=&lat=&lng=` | Public | `200`, `429`, `503` | Current grid carbon intensity from preferred enabled provider, stale cache, or DB fallback |
| `GET` | `/api/grid/history?region=&start=&end=` | Public | `200`, `400`, `429`, `503` | Historical grid carbon intensity (ISO-8601 UTC window) |
| `GET` | `/api/grid/forecast?region=&lat=&lng=&hours=` | Public | `200`, `400`, `429`, `503` | Native provider forecast (e.g., WattTime) or CarbonWise RF model (`POST` enriched with live weather only when >= 25 contiguous live hourly DB readings exist) |
| `GET` | `/api/weather/current?lat=&lng=&region=` | Public | `200`, `400`, `429`, `503` | Current temperature, humidity, wind speed, cloud cover, condition via OpenWeatherMap |
| `GET` | `/api/weather/forecast?lat=&lng=&region=&hours=` | Public | `200`, `400`, `429`, `503` | 3-hour interval forecast (3–120 hours) via OpenWeatherMap |
| `GET` | `/api/renewable/current?region=&lat=&lng=` | Public | `200`, `429`, `503` | Current renewable share / MW breakdown (`MEASURED`, `ESTIMATED`, `FORECAST`, `UNAVAILABLE`) |
| `GET` | `/api/providers/status` | Public | `200` | Secret-free provider health, preference, credential-configured status, latency, and sanitized errors |
| `PUT` | `/api/admin/providers/{providerKey}` | `SYSTEM_ADMIN` | `200`, `400`, `401`, `403` | Enable/disable, set preferred, priority, refresh interval, base URL, supported regions |
| `PUT` | `/api/admin/providers/{providerKey}/credential` | `SYSTEM_ADMIN` | `200`, `400`, `401`, `403`, `503` | Write-only AES-256-GCM encrypted credential save (requires `PROVIDER_ENCRYPTION_KEY >= 32` chars; never echoed or logged) |
| `DELETE` | `/api/admin/providers/{providerKey}/credential` | `SYSTEM_ADMIN` | `204`, `401`, `403` | Clear stored encrypted credential (reverts to env var if set) |
| `POST` | `/api/admin/providers/{providerKey}/sync?region=&lat=&lng=` | `SYSTEM_ADMIN` | `200`, `401`, `403` | Invalidate cache and trigger immediate upstream synchronization |
| `GET` | `/api/admin/providers/audit?providerKey=` | `SYSTEM_ADMIN` | `200`, `401`, `403` | Last 50 sanitized provider admin & failure audit events |

### Provider Keys & Environment Variables
- `ELECTRICITY_MAPS` — `ELECTRICITY_MAPS_ENABLED`, `ELECTRICITY_MAPS_BASE_URL` (default `https://api.electricitymap.org`), `ELECTRICITY_MAPS_API_KEY`, `ELECTRICITY_MAPS_ZONES`
- `WATTTIME` — `WATTTIME_ENABLED`, `WATTTIME_BASE_URL` (default `https://api.watttime.org`), `WATTTIME_USERNAME`, `WATTTIME_PASSWORD`, `WATTTIME_REGIONS` (converts `lbs CO2/MWh × 0.45359237 = gCO2e/kWh`)
- `INDIA_OFFICIAL_GRID` — `INDIA_GRID_ENABLED`, `INDIA_GRID_API_URL` (configurable authorized CEA / data.gov.in JSON feed; no unauthenticated real-time API assumed), `INDIA_GRID_API_KEY`, `INDIA_GRID_REGIONS`
- `OPENWEATHERMAP` — `OPENWEATHERMAP_ENABLED`, `OPENWEATHERMAP_BASE_URL` (default `https://api.openweathermap.org`), `OPENWEATHERMAP_API_KEY`
- Shared controls — `PROVIDER_SYNC_ENABLED` (`false`), `PROVIDER_DEFAULT_REGION` (`IN_NATIONAL_GRID_PROXY`), `PROVIDER_CACHE_TTL_SECONDS` (`300`), `PROVIDER_STALE_AFTER_SECONDS` (`3600`), `PROVIDER_MAX_RETRIES` (`2`), `PROVIDER_RETRY_BACKOFF_MS` (`400`), `PROVIDER_CONNECT_TIMEOUT_MS` (`5000`), `PROVIDER_READ_TIMEOUT_MS` (`10000`), `PROVIDER_RATE_LIMIT_PER_MINUTE` (`60`), `PROVIDER_ENCRYPTION_KEY` (optional, >= 32 chars).
