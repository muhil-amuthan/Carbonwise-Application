# CarbonWise Dataset Validation Report

**Validation Date:** 2026-12-20  
**Validated Directory:** `carbonwise-ai/datasets/`  
**Build & Validation Script:** Executed locally with Python 3.12.10 (`pandas`, `numpy`, `scikit-learn`).

---

## 1. Executive Summary

| Dataset | Rows | Span | Completeness | Duplicates | Nulls | Negatives | % Sum Range | Status |
| --- | :---: | --- | :---: | :---: | :---: | :---: | :---: | --- |
| `carbon_intensity_hourly.csv` | **17,989** | `2024-11-04 00:00` → `2026-12-18 23:00` | **96.72%** (17,989 / 18,600 hrs) | 0 | 0 | 0 | `99.98% – 100.02%` (mean `100.00%`) | PASS (with documented `IN` grid proxy caveat) |
| `grid_mix_daily.csv` | **747** | `2024-11-04` → `2026-12-18` | **96.39%** (747 / 775 days) | 0 | 0 | 0 | `99.98% – 100.02%` (mean `100.00%`) | PASS (with documented `IN` grid proxy caveat) |
| `tamil_nadu_grid_mix_monthly_ember.csv` *(bonus)* | **83** | `2019-01-01` → `2025-11-01` | **100.00%** (83 / 83 months) | 0 | 0 | 0 | `99.99% – 100.02%` | PASS (genuine Tamil Nadu monthly data) |
| `sensor_readings.csv` | **0** | Template only | N/A | 0 | 0 | 0 | N/A | PASS (intentionally empty header-only template) |

---

## 2. Raw Data Cleaning Log (`study2_scada.csv`)

Starting from **72,444** raw 15-minute SCADA blocks (`2024-11-04` to `2026-12-18`, 757 unique dates):

| Step | Action | Affected Records | Rationale |
| --- | --- | :---: | --- |
| 1 | Duplicate `(date, time)` removal | **0** | No duplicate timestamps in raw source. |
| 2 | Drop missing core fuel rows | **6 blocks** | At least one core fuel column (`nuclear_mw`, `wind_mw`, `solar_mw`, `hydro_mw`, `gas_mw`, `thermal_mw`, `others_mw`) was `NaN`. |
| 3 | Drop non-solar negative SCADA glitches | **2 blocks** | `2025-12-09 23:45` (`others_mw = -933 MW`, 1-block jump from `3,235 MW`) and `2026-04-30 13:15` (`hydro_mw = -4,141 MW`, 1-block drop between `10,006 MW` and `10,168 MW`). |
| 4 | Drop corrupted all-zero `hydro_mw` & `others_mw` dates | **479 blocks (5 days)** | On `2025-01-13`, `2025-02-05`, `2025-02-06`, `2025-04-26`, and `2025-09-21`, *both* `hydro_mw` and `others_mw` were simultaneously `0.0` across the entire day (physically impossible on India's grid; NLDC XLS missing-column artifact). Excluding them removed artificial `+6–12 pp` coal inflation and dropped peak hourly intensity from `763.86` to `736.89 gCO2eq/kWh`. |
| 5 | Clamp nighttime negative `solar_mw` to `0.0` | **516 blocks** | Min `-1,066 MW`, median `-12 MW`, occurring solely during dusk/night/dawn (`18:00–06:00` IST — inverter/auxiliary standby or SCADA zero-offset). |
| 6 | Reconcile `storage_gen_mw` without double-counting | **19,291 added / 1,764 already included** | Empirically, NLDC sometimes reports pumped-hydro/battery discharge separately from the 7 core fuels (`|sum_c + storage - total_gen| < |sum_c - total_gen|`) and sometimes includes it inside `hydro_mw`. Adding `storage_gen_mw` only in the former case prevented double-counting ~2.5–4 GW in May 2026. Separate storage averaged **0.71%** of total generation when present. |
| 7 | Drop unexplained large balance gap (`|resid| > 500 MW`) | **31 blocks** | Concentrated across 4 dates (`2024-11-22`, `2024-12-17`, `2026-01-07`, `2026-05-25`) where `total_gen_mw` diverged from the sum of listed fuels by 3–18 GW. After dropping, max `|residual|` across all **71,926** clean blocks is **242.0 MW** (<0.15% of typical grid output). |
| 8 | Daily completeness filter (`grid_mix_daily.csv`) | **5 partial days excluded** | Excluded days with `< 92` of 96 clean 15-min blocks so partial days never skew daily energy shares: `2024-11-20` (1), `2024-12-17` (74), `2025-04-01` (1), `2025-10-02` (63), `2026-05-25` (91). |
| 9 | Missing-hour policy | **0 values fabricated** | All **611** missing hours (18 dates absent from NLDC's archive + 5 corrupted zero-hydro dates + partial-day gaps) remain absent. No interpolation was applied to target or fuel values. |
| 10 | Weather join | **Exact IST inner join** | Open-Meteo ERA5 returned **18,600 / 18,600** non-null hourly observations (`2024-11-04 00:00` → `2026-12-18 23:00` IST) for Chennai (`13.11°N, 80.25°E`). |

---

## 3. Detailed Validation Results (All 8 Checks)

### 3.1 `carbon_intensity_hourly.csv`
1. **Column Names & Data Types:**
   - Required columns (positions 1–8): `timestamp` (`str`, ISO-8601 `YYYY-MM-DD HH:MM:SS`), `intensity` (`float64`), `solar_wind_percent` (`float64`), `hydro_percent` (`float64`), `gas_percent` (`float64`), `coal_percent` (`float64`), `temperature` (`float64`), `humidity` (`int64`).
   - Provenance/completeness columns (positions 9–15): `nuclear_percent` (`float64`), `other_percent` (`float64`), `total_generation_mw` (`float64`), `scada_blocks` (`int64`), `grid_scope` (`str`), `weather_location` (`str`), `data_status` (`str`).
2. **Missing & Duplicate Timestamps:** `0` nulls in all 15 columns, `0` duplicate timestamps, `611` absent calendar hours out of `18,600` (`96.72%` coverage). Note `17,970` of `17,989` hours (`99.89%`) aggregate all `4` 15-minute SCADA blocks (`13` have 3 blocks, `1` has 2, `5` have 1).
3. **Invalid or Negative Values:** `0` negative values across all numeric columns. All values lie inside physically valid bounds (`intensity`: `392.77–736.89 gCO2eq/kWh`, `temperature`: `19.2–40.1 °C`, `humidity`: `22–100%`).
4. **Percentage Totals:** `solar_wind_percent + hydro_percent + gas_percent + coal_percent + nuclear_percent + other_percent` spans **`99.98% – 100.02%`** (mean **`100.00%`**; rounding residual ≤ `±0.02 pp`).
5. **Chronological Ordering:** Strictly monotonically increasing and unique (`True`).
6. **Unit Consistency:** `intensity` in `gCO2eq/kWh` (IPCC AR5 lifecycle median), fuel shares in `%` (`0–100`), `total_generation_mw` in `MW`, `temperature` in `°C`, `humidity` in `% RH`, timestamps in IST (`UTC+05:30`).
7. **Outlier Detection (1.5 × IQR Rule — Retained, NOT Deleted):**

| Column | Min | Q1 | Q3 | Max | IQR Fence (`[lo, hi]`) | Flagged Count (%) | Interpretation |
| --- | :---: | :---: | :---: | :---: | :---: | :---: | --- |
| `intensity` | 392.77 | 538.09 | 669.33 | 736.89 | [341.23, 866.19] | **0** (0.00%) | Clean, unimodal/diurnal distribution (mean `600.00`, std `81.88`, median `611.60`, p05 `452.77`, p95 `709.28`). |
| `solar_wind_percent` | 0.69 | 4.85 | 25.41 | 43.13 | [-25.99, 56.25] | **0** (0.00%) | Valid monsoon + midday solar peaks up to 43.13%. |
| `hydro_percent` | 1.68 | 4.85 | 11.33 | 18.92 | [-4.87, 21.05] | **0** (0.00%) | Valid seasonal monsoon hydro cycle. |
| `gas_percent` | 0.49 | 0.92 | 1.42 | 4.87 | [0.17, 2.17] | **1,639** (9.11%) | Genuine peak-demand gas peaking spikes (retained!). |
| `coal_percent` | 45.06 | 63.12 | 80.04 | 88.62 | [37.74, 105.42] | **0** (0.00%) | Valid baseload thermal range. |
| `nuclear_percent` | 1.85 | 2.73 | 3.28 | 5.04 | [1.91, 4.10] | **465** (2.58%) | Valid low-demand night hours where flat nuclear baseload takes a larger `%` share (retained!). |
| `other_percent` | 0.62 | 0.95 | 1.72 | 5.92 | [-0.21, 2.88] | **667** (3.71%) | Evening pumped-hydro/storage discharge spikes added from May 2026 onward (retained!). |
| `temperature` | 19.2 | 26.0 | 30.5 | 40.1 | [19.25, 37.25] | **180** (1.00%) | Genuine Chennai pre-monsoon summer afternoons (37.3–40.1 °C) and one cool night (19.2 °C) (retained!). |
| `humidity` | 22 | 61 | 84 | 100 | [26.5, 118.5] | **3** (0.02%) | Brief dry-wind Chennai afternoons (22–26% RH) (retained!). |

---

### 3.2 `grid_mix_daily.csv`
- **Columns:** `date, solar_wind_percent, hydro_percent, gas_percent, coal_percent, other_percent, total_generation_mw, intensity` + provenance columns `nuclear_percent, bio_other_percent, total_generation_mu, scada_blocks, grid_scope, data_status`. (`other_percent = nuclear_percent + bio_other_percent` so the 5 primary shares total 100%.)
- **Rows / Coverage:** `747` complete days out of `775` calendar days (`96.39%`). Missing 28 days = 18 absent NLDC files + 5 corrupted zero-hydro days + 5 partial days (`<92` blocks).
- **Nulls / Duplicates / Negatives:** `0` / `0` / `0`.
- **Chronological Ordering:** Strictly increasing and unique (`True`).
- **Percentage Totals:** **`99.98% – 100.02%`** (mean **`100.0002%`**).
- **Daily Intensity:** `509.25 – 668.00 gCO2eq/kWh` (`0` IQR outliers).
- **Other IQR Flags (All Genuine, Retained):** `solar_wind_percent`: 5 days (0.67%, peak monsoon wind+solar `22.4–23.8%`); `gas_percent`: 56 days (7.50%, summer peaking `2.1–3.3%`); `other_percent`: 33 days (4.42%, higher storage share in 2026); `total_generation_mw`: 3 days (0.40%, max `252,329 MW` summer peak).

#### How Daily Generation Mix Relates to Carbon Intensity (Pearson `r` vs. `intensity`)

| Fuel Share / Metric | Pearson `r` with `intensity` | Physical Interpretation |
| --- | :---: | --- |
| `coal_percent` | **`+0.9984`** | Coal/thermal (EF `820 gCO2eq/kWh`) dominates the grid (60–80%), so coal share explains nearly all daily carbon-intensity variance. |
| `hydro_percent` | **`-0.8265`** | Monsoon hydro surge (EF `24`) directly displaces coal baseload, driving intensity toward `~510 gCO2eq/kWh`. |
| `solar_wind_percent` | **`-0.8132`** | High wind (EF `11`) and solar (EF `48`) days sharply reduce coal share and carbon intensity. |
| `total_generation_mw` | **`-0.4402`** | Higher generation in India's peak summer/monsoon months coincides with stronger solar/wind/hydro output, slightly lowering average intensity. |
| `gas_percent` | **`-0.1397`** | Small share (`0.72–3.31%`), intermediate EF (`490`), mild negative correlation when displacing coal. |
| `nuclear_percent` | **`+0.3661`** | Nuclear MW is nearly constant (baseload); its *percentage* rises on low-demand winter/mild nights when hydro & wind are also lower and coal `%` is higher (spurious denominator effect — NOT because nuclear emits CO₂!). |

---

### 3.3 Independent Cross-Validation (Two External Benchmarks)

1. **vs. Ember India Monthly CO₂ Intensity (`2024-11` → `2025-11`, 13 overlapping months):**
   - Our SCADA-estimated monthly mean: **`602.75 gCO2eq/kWh`**
   - Ember India Total reported mean: **`598.44 gCO2eq/kWh`**
   - Mean bias: **`+4.31 gCO2eq/kWh` (+0.72%)** | MAE: **`4.32 gCO2eq/kWh`** | **Pearson `r = 0.9966`**

| Month | SCADA Est. (`gCO2eq/kWh`) | Ember India (`gCO2eq/kWh`) | Diff |
| :---: | :---: | :---: | :---: |
| `2024-11` | 651.78 | 640.99 | +10.79 |
| `2024-12` | 638.55 | 636.01 | +2.54 |
| `2025-01` | 647.35 | 641.12 | +6.23 |
| `2025-02` | 653.09 | 644.44 | +8.65 |
| `2025-03` | 641.09 | 634.28 | +6.81 |
| `2025-04` | 621.74 | 621.66 | +0.08 |
| `2025-05` | 592.17 | 590.73 | +1.44 |
| `2025-06` | 561.28 | 561.36 | -0.08 |
| `2025-07` | 542.35 | 532.14 | +10.21 |
| `2025-08` | 542.91 | 540.93 | +1.98 |
| `2025-09` | 546.71 | 546.04 | +0.67 |
| `2025-10` | 578.48 | 576.34 | +2.14 |
| `2025-11` | 618.21 | 613.65 | +4.56 |

2. **vs. NLDC Daily `MOP_E` Summary (`study1_daily.csv`, 747 overlapping days):**
   - Total daily generation `MU/day` **Pearson `r = 0.9938`**
   - Mean `study1_daily`: `5,224.1 MU/day` vs. mean SCADA `total_generation_mu`: `4,911.4 MU/day` (`6.00%` offset because `MOP_E` tracks broader daily total generation while real-time SCADA tracks net telemetered injection; fuel *percentages* agree within `<0.4 pp`).

3. **Tamil Nadu State Comparison (`tamil_nadu_grid_mix_monthly_ember.csv`, 83 months):**
   - `0` nulls, `0` duplicates, `%` sums `99.99% – 100.02%`.
   - All-time (`2019-01`–`2025-11`) mean intensity: **`486.58 gCO2eq/kWh`** (range `312.84 – 663.13`).
   - Recent (`2024-11`–`2025-11`) mean intensity: **`434.99 gCO2eq/kWh`** (**163.45 gCO2eq/kWh cleaner** than All-India's `598.44`).
   - Latest month (`2025-11`): Coal `59.43%`, Solar `14.83%`, Wind `8.42%` (`23.25%` solar+wind), Nuclear `8.79%`, Hydro `6.82%`, Gas `1.35%`, Other `0.36%`, Intensity **`505.50 gCO2eq/kWh`**, Avg Generation `12,093.53 MW` (`8,707.34 GWh`).

### 3.4 `sensor_readings.csv`
- Header verified: `timestamp,device_id,location,co2_ppm,pm25,pm10,temperature,humidity`.
- Data rows: **`0`** (intentionally blank pending physical ESP32 + MH-Z19B + PMS5003 + DHT22 deployment).

---

## 4. Machine Learning Compatibility & Leakage-Free Benchmark

> [!WARNING]
> **Two Leakage / Bug Issues Identified in Existing Repo Code**
> 1. In `carbonwise-ai/preprocessing/data_cleaner.py` line 25, `df['intensity'].rolling(window=6).mean()` includes the **current row** (`t`), causing target leakage when predicting `intensity[t]` in `train.py`. For next-hour forecasting (`target = intensity[t+1]`) using only past readings for the rolling window, compute **`intensity.shift(1).rolling(6).mean()`** (strictly `t-6..t-1`).
> 2. Reindex onto a strict hourly clock grid (`freq='h'`) **before** calling `.shift()` or `.rolling()` so lags never silently bridge across the 611 missing hours.
> 3. Also in `data_cleaner.py`, `df.fillna(method='ffill').fillna(method='bfill')` uses deprecated pandas syntax and can leak future values (`bfill`) into earlier rows — replace with strict gap-aware `dropna()`.

### Leak-Free Next-Hour Random Forest Test (Chronological 80 / 20 Split)
- **Usable strict clock-hour samples:** `17,404` (`585` rows dropped strictly at start-of-series warm-up and gap boundaries — no fabricated values)
- **Train split (80%):** `13,923` rows (`2024-11-05 00:00` → `2026-07-24 20:00`)
- **Test split (20%):** `3,481` rows (`2026-07-24 21:00` → `2026-12-18 22:00`)
- **Model:** `RandomForestRegressor(n_estimators=150, max_depth=16, min_samples_split=5, random_state=42)`
- **Target:** `intensity[t+1]` (`gCO2eq/kWh`)

| Model | MAE (`gCO2eq/kWh`) | RMSE (`gCO2eq/kWh`) | R² | MAPE (%) |
| --- | :---: | :---: | :---: | :---: |
| **Random Forest (next-hour)** | **6.89** | **9.58** | **0.9879** | **1.25%** |
| Naive Persistence Baseline (`ŷ[t+1] = intensity[t]`) | 18.59 | 26.68 | 0.9059 | 3.41% |

**Improvement over naive persistence:** **−62.9% MAE**, **−64.1% RMSE**.

**Feature Importances (Top 12):**

| Rank | Feature | Importance | Role |
| :---: | --- | :---: | --- |
| 1 | `intensity_lag_0` (`t`) | 0.9191 | Most recent known carbon intensity at forecast origin `t` |
| 2 | `hour` | 0.0497 | Captures predictable solar sunrise/sunset ramping |
| 3 | `intensity_rolling_6h_past` (`t-6..t-1`) | 0.0125 | Recent multi-hour trend (strictly past!) |
| 4 | `intensity_lag_1` (`t-1`) | 0.0065 | Short-term momentum / slope |
| 5 | `intensity_lag_2` (`t-2`) | 0.0055 | Short-term curvature |
| 6 | `temperature` (`t`) | 0.0019 | Chennai point weather (low due to `IN` vs Chennai scope mismatch) |
| 7 | `intensity_lag_6` (`t-6`) | 0.0017 | Quarter-day context |
| 8 | `month` | 0.0014 | Seasonal monsoon/winter shift |
| 9 | `intensity_lag_24` (`t-24`) | 0.0008 | Same hour previous day |
| 10 | `humidity` (`t`) | 0.0006 | Chennai point humidity |
| 11 | `day_of_week` | 0.0003 | Weekday load effect |
| 12 | `is_weekend` | 0.0000 | Minimal incremental signal beyond `day_of_week` |
