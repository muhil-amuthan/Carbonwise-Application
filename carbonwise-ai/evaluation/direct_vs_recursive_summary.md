# CarbonWise AI: Direct vs. Recursive Multi-Horizon Evaluation

- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)
- **Existing Production Baseline:** `saved_models/random_forest_carbon.pkl` (**unmodified**, recursive rollout)
- **Grid Scope Disclosure:** `IN_NATIONAL_GRID_PROXY` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)
- **Weather Location Disclosure:** Chennai, TN (13.11N, 80.25E) (point ERA5 reanalysis paired with national grid mix)
- **Features Used (11, exact order — unchanged):** `hour, day_of_week, month, is_weekend, temperature, humidity, intensity, intensity_lag_1, intensity_lag_6, intensity_lag_24, intensity_rolling_6h`

## 1. Purged Chronological Split (Zero Target Overlap)

- **Global training target cutoff:** `target_timestamp <= 2026-07-24 21:00:00`
- **Held-out test origin start:** `origin_timestamp >= 2026-07-24 21:00:00`
- For each direct horizon `h`, training rows whose `t + h` target would fall past the cutoff are **purged** so no direct model ever sees a test-period label.
- All three methods (Direct RF, Recursive RF, Persistence) are evaluated on the **exact inner-joined `(origin_timestamp, target_timestamp)` pairs**.

| Horizon | Train Rows | Purged Origin Gap | Test Pairs | Direct Train Max Target |
| :---: | :---: | :---: | :---: | --- |
| **1h** | 13923 | 0h | 3481 | `2026-07-24 21:00:00` |
| **6h** | 13815 | 5h | 3471 | `2026-07-24 21:00:00` |
| **12h** | 13693 | 11h | 3459 | `2026-07-24 21:00:00` |
| **24h** | 13455 | 23h | 3435 | `2026-07-24 21:00:00` |

## 2. MAE / RMSE / R² / MAPE Comparison by Horizon

| Horizon | Model | MAE | RMSE | R² | MAPE (%) | MAE Δ vs. Recursive | MAE Δ vs. Persistence |
| :---: | --- | :---: | :---: | :---: | :---: | :---: | :---: |
| **1h** | **Direct RF** | 6.83 | 9.51 | 0.988 | 1.24% | +0.00% | +63.26% |
| 1h | Recursive RF | 6.83 | 9.51 | 0.988 | 1.24% | 0.00% | N/A |
| 1h | Persistence `I(t)` | 18.59 | 26.68 | 0.9059 | 3.41% | N/A | 0.00% |
| **6h** | **Direct RF** | 19.89 | 26.34 | 0.9082 | 3.66% | +10.24% | +79.75% |
| 6h | Recursive RF | 22.16 | 28.74 | 0.8907 | 4.04% | 0.00% | N/A |
| 6h | Persistence `I(t)` | 98.23 | 119.72 | -0.8965 | 18.28% | N/A | 0.00% |
| **12h** | **Direct RF** | 21.34 | 27.22 | 0.9022 | 3.8% | +18.05% | +83.46% |
| 12h | Recursive RF | 26.04 | 32.73 | 0.8586 | 4.72% | 0.00% | N/A |
| 12h | Persistence `I(t)` | 129.0 | 147.64 | -1.8781 | 23.39% | N/A | 0.00% |
| **24h** | **Direct RF** | 9.84 | 12.78 | 0.9785 | 1.8% | +46.11% | -4.90% |
| 24h | Recursive RF | 18.26 | 23.07 | 0.9297 | 3.28% | 0.00% | N/A |
| 24h | Persistence `I(t)` | 9.38 | 12.45 | 0.9796 | 1.7% | N/A | 0.00% |

*Units: MAE and RMSE in `gCO2eq/kWh`. Positive `MAE Δ` means lower error (improvement).*

## 3. Saved Direct Artifacts

| Horizon | Path | Size (MB) | Beats Recursive MAE? | Beats Persistence MAE? |
| :---: | --- | :---: | :---: | :---: |
| **1h** | `saved_models/random_forest_carbon_1h.pkl` | 17.56 | No | Yes |
| **6h** | `saved_models/random_forest_carbon_6h.pkl` | 16.22 | Yes | Yes |
| **12h** | `saved_models/random_forest_carbon_12h.pkl` | 15.29 | Yes | Yes |
| **24h** | `saved_models/random_forest_carbon_24h.pkl` | 14.77 | Yes | No |

## 4. Limitations & Notes

- **Proxy scope:** Metrics reflect All-India National Grid SCADA generation mix paired with Chennai ERA5 weather, not a Tamil Nadu-only feed.
- **No future weather used:** Direct models use only origin-time `temperature(t)` and `humidity(t)` (identical feature set to training; zero future-weather leakage).
- **Model promotion rule:** `prediction/predictor.py` should only route horizons to direct models where actual backtesting proves improvement over recursive RF.
