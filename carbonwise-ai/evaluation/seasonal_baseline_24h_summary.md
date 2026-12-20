# CarbonWise AI: Seasonal Persistence Baseline Evaluation (24h Horizon)

- **Status:** Experimental evaluation only (**NO production files or artifacts modified**)
- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)
- **Grid Scope Disclosure:** `IN_NATIONAL_GRID_PROXY` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)
- **Weather Location Disclosure:** Chennai, TN (13.11N, 80.25E) (point ERA5 reanalysis paired with national grid mix; no future weather used)

## 1. Exact Baseline Definitions

For every 24-hour forecast origin `t` with target timestamp `T = t + 24h`:

| Baseline | Formula | Lookup Timestamp | Note |
| --- | --- | --- | --- |
| **Current persistence** | `I(t)` | `t` | Last observed value at forecast origin |
| **Previous-day same-hour persistence** | `I(T - 24h)` | `t + 24h - 24h = t` | Algebraically identical to `I(t)` for a 24h horizon |
| **Previous-week same-hour persistence** | `I(T - 168h)` | `t + 24h - 168h = t - 144h` | Same weekday & hour one week earlier (`6` days prior to origin `t`) |
| **Direct RF 24h** | `RF_24h(X_t)` | `X` at origin `t` | Unmodified saved `saved_models/random_forest_carbon_24h.pkl` output |
| **50/50 Blends** | `0.5 * Direct + 0.5 * Baseline` | Strictly `<= t` | Fixed equal weights; zero test-set tuning |

## 2. Test Origin Window & Missing-History Exclusions

- **Exact direct 24h test origin window:** `2026-07-24 21:00:00` → `2026-12-17 23:00:00` (`3435` origins)
- **Corresponding target window:** `2026-07-25 21:00:00` → `2026-12-18 23:00:00`
- **Strict common-origin intersection (all baselines available):** **`3411`** origins (`24` excluded due to missing exact `t - 144h` historical timestamps; zero substitution/imputation)
- **Missing `t - 144h` calendar dates encountered:** `['2026-11-23']`

### Availability per Baseline (Unrestricted Available Origins)

| Method | Valid Samples | Excluded (Missing History) | MAE | RMSE | R² | MAPE (%) |
| --- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Current persistence I(t)** | 3435 | 0 | 9.38 | 12.45 | 0.9796 | 1.7% |
| **Prev-day same-hour I(target-24h) = I(t)** | 3435 | 0 | 9.38 | 12.45 | 0.9796 | 1.7% |
| **Prev-week same-hour I(target-168h) = I(t-144h)** | 3411 | 24 | 18.06 | 23.43 | 0.9276 | 3.22% |
| **Direct RF 24h** | 3435 | 0 | 9.84 | 12.78 | 0.9785 | 1.8% |
| **50/50 Direct RF + Current I(t)** | 3435 | 0 | 9.31 | 12.19 | 0.9804 | 1.69% |
| **50/50 Direct RF + Prev-day I(target-24h)** | 3435 | 0 | 9.31 | 12.19 | 0.9804 | 1.69% |
| **50/50 Direct RF + Prev-week I(t-144h)** | 3411 | 24 | 11.76 | 14.99 | 0.9704 | 2.11% |

## 3. Strict Identical-Origin Comparison (`n = 3411` Common Origins)

| Method | MAE | RMSE | R² | MAPE (%) | Δ MAE vs. Current `I(t)` | Δ MAE vs. Direct RF |
| --- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Current persistence I(t)** | 9.39 | 12.47 | 0.9795 | 1.7% | +0.00% | +4.67% |
| **Prev-day same-hour I(target-24h) = I(t)** | 9.39 | 12.47 | 0.9795 | 1.7% | +0.00% | +4.67% |
| **Prev-week same-hour I(target-168h) = I(t-144h)** | 18.06 | 23.43 | 0.9276 | 3.22% | -92.33% | -83.35% |
| **Direct RF 24h** | 9.85 | 12.79 | 0.9784 | 1.8% | -4.90% | +0.00% |
| **50/50 Direct RF + Current I(t)** | 9.32 | 12.21 | 0.9803 | 1.69% | +0.75% | +5.38% |
| **50/50 Direct RF + Prev-day I(target-24h)** | 9.32 | 12.21 | 0.9803 | 1.69% | +0.75% | +5.38% |
| **50/50 Direct RF + Prev-week I(t-144h)** | 11.76 | 14.99 | 0.9704 | 2.11% | -25.24% | -19.39% |

*Units: MAE and RMSE in `gCO2eq/kWh`. Positive `Δ MAE` means lower error (improvement).*

## 4. Conclusion

- **Best method on common `3411` origins:** `50/50 Direct RF + Current I(t)` (MAE `9.32`, RMSE `12.21`, R² `0.9803`, MAPE `1.69%`).
- **Beats current persistence `I(t)` (MAE `9.39`)?** Yes
- **Production status:** No model was promoted; `predictor.py`, `api/app.py`, and all existing `saved_models/*.pkl` artifacts remain untouched.
