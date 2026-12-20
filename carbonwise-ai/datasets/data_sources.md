# CarbonWise Data Sources & Provenance

**Retrieval Date:** 2026-12-20  
**Target Region (Project Goal):** Tamil Nadu, India  
**Delivered Files Directory:** `carbonwise-ai/datasets/`

> [!IMPORTANT]
> **Critical Geographic Scope Disclosure:** No free, unauthenticated public data source releases **measured hourly Tamil Nadu-only electricity generation mix** or **hourly Tamil Nadu carbon intensity (`gCO2eq/kWh`)**. Rather than fabricating, downscaling, or inventing hourly state data, `carbon_intensity_hourly.csv` and `grid_mix_daily.csv` use genuine **All-India National Grid real-time 15-minute SCADA generation mix** (marked `grid_scope = IN_NATIONAL_GRID_PROXY`) sourced from NLDC / Grid-India. A separate, genuine **Tamil Nadu-only** monthly dataset (`tamil_nadu_grid_mix_monthly_ember.csv`, Jan 2019 – Nov 2025) is included alongside them as state-level ground truth.

---

## 1. Delivered Files Overview

| File | Geographic Scope | Temporal Granularity & Span | Rows | Primary Data Type |
| --- | --- | --- | --- | --- |
| `carbon_intensity_hourly.csv` | Grid: All-India National Grid (`IN_NATIONAL_GRID_PROXY`)<br>Weather: Chennai, Tamil Nadu (`13.1107°N, 80.2459°E`) | Hourly (IST, UTC+05:30)<br>`2024-11-04 00:00` → `2026-12-18 23:00` | 17,989 | Generation mix: **Measured** (SCADA)<br>Intensity: **Estimated** (IPCC AR5 lifecycle EF)<br>Weather: **Modeled / Reanalysis** (ERA5) |
| `grid_mix_daily.csv` | All-India National Grid (`IN_NATIONAL_GRID_PROXY`) | Daily (IST calendar date)<br>`2024-11-04` → `2026-12-18` | 747 | Generation mix: **Measured** (SCADA)<br>Intensity: **Estimated** (IPCC AR5 lifecycle EF) |
| `tamil_nadu_grid_mix_monthly_ember.csv` *(bonus reference)* | **Tamil Nadu, India** (state-only) | Monthly<br>`2019-01-01` → `2025-11-01` | 83 | Generation mix: **Reported / Compiled**<br>Intensity: **Estimated** (IPCC AR5 lifecycle EF) |
| `sensor_readings.csv` | Unassigned (hardware template) | Template (no observations) | 0 | **Empty template** (no simulated values) |

---

## 2. Primary Source Catalog

### 2.1 Grid-India / NLDC 15-Minute Real-Time SCADA Generation Mix
- **Original Authority:** National Load Despatch Centre (NLDC) / Grid Controller of India Limited (Grid-India, formerly POSOCO)
  - Official portal: <https://grid-india.in/en/reports/daily-psp-report>
  - Daily Power System Position (PSP) XLS reports, `TimeSeries` sheet (96 × 15-minute blocks per day)
- **Structured Mirror Used:** `Deducinnamoroll/Grid-Sentinel` (`Dataset/study2_scada.csv`), cross-checked against `Dataset/study1_daily.csv`
  - Repository: <https://github.com/Deducinnamoroll/Grid-Sentinel>
  - Raw file: <https://raw.githubusercontent.com/Deducinnamoroll/Grid-Sentinel/HEAD/Dataset/study2_scada.csv>
  - Companion Kaggle dataset: `halcyonvector/india-power-grid-nldc-daily-psp-reports`
- **License:** CC BY-SA 4.0 (per `Dataset/dataset-metadata.json`; attribute NLDC / Grid-India and Grid-Sentinel)
- **Retrieval Date:** 2026-12-20
- **Coverage:** `2024-11-04` through `2026-12-18` (757 raw dates, 72,444 15-min blocks; 71,926 blocks retained after anomaly cleaning)
- **Timezone:** Indian Standard Time (IST, `UTC+05:30`), confirmed empirically by midday solar generation peak (`11:00–13:00`).
- **Measured vs. Estimated:** Fuel-wise MW outputs (`nuclear_mw`, `wind_mw`, `solar_mw`, `hydro_mw`, `gas_mw`, `thermal_mw`, `others_mw`, `storage_gen_mw`, `total_gen_mw`) are **measured** real-time telemetered grid SCADA values. Derived `intensity` (`gCO2eq/kWh`) is **estimated** using published IPCC AR5 lifecycle emission factors (Section 3).
- **Important Note on `coal_percent`:** NLDC SCADA groups coal and lignite under `thermal_mw`. Cross-checking `study1_daily.csv` (`gen_coal_mu` vs `gen_lignite_mu`) over `2024-11-04` to `2026-12-18` shows lignite is **2.33%** of combined thermal generation (coal is **97.67%**).

### 2.2 Open-Meteo Historical Weather API (ERA5 Reanalysis)
- **Source URL:** <https://archive-api.open-meteo.com/v1/archive>
- **Underlying Dataset:** ECMWF ERA5 / ERA5-Land reanalysis (with Open-Meteo's seamless operational archive covering the most recent ~5-day tail if ERA5 has not yet finalized)
- **Query Parameters:**
  - Requested location: Chennai, Tamil Nadu, India (`latitude=13.0827`, `longitude=80.2707`) — matches the base coordinate in `carbonwise-ai/prediction/predictor.py`
  - Returned ERA5 grid cell: `13.110721°N, 80.2459°E`, elevation `12.0 m`
  - Variables: `temperature_2m` (`°C`), `relative_humidity_2m` (`%`)
  - Range: `2024-11-04` to `2026-12-18` (`timezone=Asia/Kolkata`)
- **License:** CC BY 4.0 for non-commercial use (commercial use requires a paid Open-Meteo plan). Attribution: *Weather data by [Open-Meteo.com](https://open-meteo.com/)*.
- **Retrieval Date:** 2026-12-20
- **Measured vs. Modeled:** **Reanalysis / Modeled** gridded meteorological output assimilating surface stations, radiosondes, and satellite observations. Not a single physical rooftop sensor reading.

### 2.3 Ember India Electricity Data (Monthly State-Level Ground Truth & Cross-Check)
- **Source Page:** <https://ember-energy.org/data/india-electricity-data/>
- **Direct CSV URL:** <https://files.ember-energy.org/public-downloads/india_monthly_full_release_long_format.csv>
- **License:** CC BY 4.0 (attribution: *Ember India Electricity Data*)
- **Retrieval Date:** 2026-12-20
- **Coverage:** `2019-01-01` to `2025-11-01` (83 months) for both **Tamil Nadu** and **India Total**.
- **Usage in CarbonWise:**
  1. Produced companion dataset `tamil_nadu_grid_mix_monthly_ember.csv` (100% genuine Tamil Nadu fuel mix + CO₂ intensity).
  2. Verified the exact IPCC AR5 lifecycle emission factors used by Ember (`Coal: 820`, `Gas: 490`, `Hydro: 24`, `Nuclear: 12`, `Solar: 48`, `Wind: 11`, `Bioenergy: 230`, `Other Fossil: 700`, `Other Renewables: 38 gCO2eq/kWh`).
  3. Cross-validated our SCADA-derived monthly All-India intensity over 13 overlapping months (`2024-11`–`2025-11`), yielding **Pearson `r = 0.9966`** and mean difference **`+4.31 gCO2eq/kWh`**.

### 2.4 Reference Benchmarks Checked (Not Directly Bundled)
- **CEA CO₂ Baseline Database for the Indian Power Sector** (<https://cea.nic.in>): Latest official **Version 22.0** (FY 2025–26) reports All-India weighted average direct combustion EF of **675 gCO2/kWh** (FY 2024–25 v21.0: **710 gCO2/kWh**). These figures are *direct* combustion-only for grid-connected stations (excluding solar/wind upstream lifecycle, differing in boundary from IPCC AR5 lifecycle intensity).
- **CHETNA-Power Plants (Zenodo `10.5281/zenodo.21865308`, CC BY 4.0):** Verified accessible unit-level **daily** generation and CO₂ emissions for Indian coal, gas, diesel, hydro, and nuclear plants (2018–2025), including Tamil Nadu units. Not used for `grid_mix_daily.csv` because it **excludes solar and wind**, so total-mix percentages cannot sum to 100%.

---

## 3. Carbon Intensity Calculation Methodology

Carbon intensity is reported in **`gCO2eq/kWh`** on a **lifecycle basis** (cradle-to-grave median values from **IPCC AR5 WGIII Annex III, Table A.III.2**, 2014 — consistent with Electricity Maps' global default basis and verified empirically to match Ember India's CSV):

$$\text{intensity}\;[\text{gCO}_2\text{eq/kWh}] = \frac{\sum_i P_i\;\text{[MW]} \times \text{EF}_i\;\text{[gCO}_2\text{eq/kWh]}}{\sum_i P_i\;\text{[MW]}}$$

| SCADA Category | Applied EF (`gCO2eq/kWh`) | Basis / Justification |
| --- | :---: | --- |
| `thermal_mw` (coal + 2.33% lignite) | **820.0** | IPCC AR5 median, pulverized coal |
| `gas_mw` | **490.0** | IPCC AR5 median, combined-cycle gas |
| `hydro_mw` | **24.0** | IPCC AR5 median, hydropower |
| `solar_mw` (clamped ≥ 0) | **48.0** | IPCC AR5 median, utility-scale solar PV |
| `wind_mw` | **11.0** | IPCC AR5 median, onshore wind |
| `nuclear_mw` | **12.0** | IPCC AR5 median, nuclear |
| `others_mw` (bioenergy + other fossil + other RE) | **208.3** | Empirical energy-weighted Ember India Total EF (`2024-11`–`2025-11`): Bioenergy 81.42% × 230 + Other Fossil 2.11% × 700 + Other RE 16.47% × 38 |
| `storage_sep_mw` (only when reported separately outside `sum_c`) | **24.0** | Pumped-hydro / storage infrastructure lifecycle proxy (0.71% of total MW when present; charging emissions are already counted in generation) |

> **Important Unit & Boundary Note:** Lifecycle `gCO2eq/kWh` includes upstream fuel extraction and plant/panel manufacturing emissions, whereas CEA's CO₂ Baseline Database reports *direct* stack combustion `gCO2/kWh`. Also, `intensity` is computed from **domestic production mix** (electricity generated), not consumption-weighted interstate import/export flows.

---

## 4. Data Limitations & Why Tamil Nadu Hourly Data Was Unavailable

| Source Checked | Status on 2026-12-20 | Limitation |
| --- | --- | --- |
| **TNSLDC (`tnebsldc.org`, `portal.tnebsldc.org/tngendemand`)** | Checked | Demand/generation portal requires login; `/reports1/` returns HTTP 403; `/solar/index.html` returns HTTP 500; `/PureASPUpload/schgen2017/` returns HTTP 404. |
| **TANTRANSCO / TANGEDCO (`tantransco.org`, `tangedco.org`)** | Checked | Corporate portals link to `tnebsldc.org` and `tnpgcl.org`; no public hourly/daily generation CSV/XLS archive. |
| **SRLDC (`srldc.in`) & Grid-India direct (`report.grid-india.in`)** | Checked | Direct access encountered SSL/DNS errors; regional reports are PDF/XLS rather than open TN hourly CSVs. |
| **Electricity Maps (`portal.electricitymaps.com`)** | Checked | Public bulk CSV downloads discontinued; historical hourly CSVs require approved academic non-commercial access or paid API key. |
| **India Energy Atlas (`energymap.in`)** | Checked | Offers live Tamil Nadu grid/carbon dashboard, but programmatic historical Data API requires an API key. |
| **Ember India Electricity Data** | Retrieved | Genuine Tamil Nadu fuel mix + CO₂ intensity, **monthly resolution only** (through `2025-11`). |

### Key Analytical Limitations to Disclose in Any Report / Thesis
1. **National vs. State Carbon Intensity Gap:** From `2024-11` to `2025-11`, Tamil Nadu's monthly CO₂ intensity averaged **`434.99 gCO2eq/kWh`** (Ember), compared to **`598.44 gCO2eq/kWh`** for All-India Total (**163.45 gCO2eq/kWh lower** in Tamil Nadu due to higher wind, solar, and nuclear shares — e.g., in `2025-11`, Tamil Nadu was 23.25% solar+wind and 8.79% nuclear vs. ~14% solar+wind and ~3% nuclear nationally).
2. **Spatial Mismatch Between Weather and Grid Mix:** `carbon_intensity_hourly.csv` pairs All-India SCADA generation mix with **Chennai, Tamil Nadu** point weather (`13.11°N, 80.25°E`). While this tests the CarbonWise ML pipeline end-to-end with real Chennai weather, Chennai temperature/humidity does not explain national-scale solar/wind output — reflected in low weather feature importance (`temperature`: `0.0019`, `humidity`: `0.0006`).
3. **Production Mix vs. Consumption Mix:** Does not capture emissions embedded in interstate power imports into Tamil Nadu from the Southern Region (`SR`) or national grid.
4. **No Forecast-Gap Imputation:** 611 missing hours (`3.28%` of calendar span) caused by missing NLDC daily files or corrupted source days are **left absent** rather than interpolated.

### Credible Upgrade Paths for Tamil Nadu-Specific Hourly Data
1. **Electricity Maps Academic Access:** Apply at <https://portal.electricitymaps.com> with your student/university email for historical hourly `IN-SO` / `IN-TN` CSVs (non-commercial research).
2. **India Energy Atlas Data API:** Request academic/student API access at <https://www.energymap.in/> for Tamil Nadu 15-minute/hourly generation and carbon intensity.
3. **WattTime API:** Check current zone coverage and academic tier at <https://watttime.org/>.
4. **Multi-region Weather Upgrade (if modeling All-India):** Query Open-Meteo across major solar/wind/load hubs (e.g., Rajasthan, Gujarat, Tamil Nadu, Maharashtra, Delhi) and average/weight by installed capacity.

---

## 5. IoT Sensor Readings (`sensor_readings.csv`) & Hardware Guide

Real ESP32 sensor measurements are **not present** in this repository and no live hardware feed is accessible. Per project integrity requirements, `sensor_readings.csv` is delivered strictly as an **empty header-only template** (`0` data rows — zero simulated readings).

### Expected Schema & Operating Ranges

| Column | Type | Unit | Expected Valid Range | Supplying Hardware |
| --- | --- | --- | --- | --- |
| `timestamp` | ISO-8601 string | `UTC+05:30` (IST) | `YYYY-MM-DD HH:MM:SS` | NTP sync on ESP32 (`configTime`) or backend/gateway ingestion clock |
| `device_id` | string | identifier | e.g., `esp32_sensor_01` | Firmware constant (`MQTT_CLIENT_ID`) |
| `location` | string | text / label | e.g., room/site name | Configured device metadata mapping on gateway/backend |
| `co2_ppm` | float | `ppm` | `0–5000` (ambient ~`400–2000`) | **MH-Z19B** (NDIR CO₂ sensor, UART2 RX: GPIO 16 / TX: GPIO 17, 9600 baud, ±50 ppm) |
| `pm25` | float | `μg/m³` | `0–1000` | **PMS5003** (laser particulate sensor, UART1 RX: GPIO 18 / TX: GPIO 19, 9600 baud, ±10%) |
| `pm10` | float | `μg/m³` | `0–1000` (`pm10 >= pm25`) | **PMS5003** (same 32-byte Plantower frame: bytes 12–13 for PM2.5 ATM, 14–15 for PM10 ATM) |
| `temperature` | float | `°C` | `-40 to 80` (Chennai ~`18–45`) | **DHT22** (GPIO 23, ±0.5 °C) |
| `humidity` | float | `% RH` | `0–100` | **DHT22** (GPIO 23, ±2% RH) |

### How the CarbonWise Hardware Stack Supplies These Readings
1. **MH-Z19B → `co2_ppm`:** ESP32 sends the 9-byte read command `FF 01 86 00 00 00 00 00 79` over UART2 (`9600 8N1`). Response bytes `[2]` and `[3]` give `(high << 8) + low` ppm (implemented in `carbonwise-iot/esp32/sensor_node.cpp`). Validate checksum byte `[8]` and allow ~3 min warm-up plus periodic 400 ppm outdoor baseline calibration (ABC).
2. **PMS5003 → `pm25`, `pm10`:** Wire PMS5003 TX → ESP32 RX (GPIO 18) and RX → TX (GPIO 19) using `HardwareSerial(1)` at `9600 8N1` (5 V supply to fan, 3.3 V logic). Parse the 32-byte frame starting `0x42 0x4D`, verify the 16-bit checksum across bytes `0..29`, and extract atmospheric PM2.5 (bytes `12–13`) and PM10 (bytes `14–15`).
   - *Code note:* In the current `carbonwise-iot/esp32/sensor_node.cpp`, PMS5003 reading is not yet wired into `loop()` — it currently publishes hardcoded `0.0, 0.0` for `pm25, pm10`. Also replace `temp != NAN && humidity != NAN` with `!isnan(temp) && !isnan(humidity)` (since `NAN != NAN` always evaluates to `true` in C++).
3. **DHT22 → `temperature`, `humidity`:** Read over GPIO 23 at ≥2 s intervals (configured at 30 s in `sensor_node.cpp`).
4. **MQTT → CSV Logging:** ESP32 publishes JSON to `carbonwise/sensor/data`. Your gateway/backend (`carbonwise-iot/gateway/mqtt_gateway.py`) should attach an NTP-synchronized IST `timestamp` and `location`, map `sensorId → device_id` and `co2 → co2_ppm`, validate ranges/checksums, and append real readings to `sensor_readings.csv`.
5. **External Reference (Not ESP32 Data):** If you need real outdoor ambient PM2.5/PM10 validation baselines for Chennai before deploying ESP32 nodes, use official **CPCB / TNPCB** station data via OpenAQ (<https://openaq.org/>) — keep it in a separate file so it is never confused with ESP32 device telemetry.
