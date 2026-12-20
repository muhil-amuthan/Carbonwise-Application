# CarbonWise AI Backtest & Horizon Evaluation Summary

- **Model Evaluated:** `RandomForestRegressor` (`saved_models/random_forest_carbon.pkl`, **not retrained or modified**)
- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)
- **Grid Scope Disclosure:** `IN_NATIONAL_GRID_PROXY` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)
- **Weather Location Disclosure:** Chennai, TN (13.11N, 80.25E) (point ERA5 reanalysis paired with national grid mix)
- **Features Used (11, exact order):** `hour, day_of_week, month, is_weekend, temperature, humidity, intensity, intensity_lag_1, intensity_lag_6, intensity_lag_24, intensity_rolling_6h`

## 1. Chronological Split & Leakage-Prevention Audit

| Partition | Rows (1h setup) | Timestamp Range | Note |
| --- | :---: | --- | --- |
| **Train (80%)** | 13923 | `2024-11-05 00:00:00` → `2026-07-24 20:00:00` | Last training target timestamp: `2026-07-24 21:00:00` |
| **Test (20%)** | 3481 | `2026-07-24 21:00:00` → `2026-12-18 22:00:00` | Strict held-out origins (`3483` origins with full 25h history; origin eligibility independent of future target availability) |

Safeguards enforced:
- Strict chronological ordering — **no random shuffling**.
- Zero target overlap between train (`<= 2026-07-24 21:00:00`) and test (`>= 2026-07-24 22:00:00`).
- Each forecast origin `t` uses only observed intensities `I(t-24..t)`, observed `temperature(t)` / `humidity(t)` (persisted for steps `>= 2`; **no future weather peek**), and the model's own prior predictions for recursive steps `2..24`.
- Missing hourly gaps are preserved (`freq='h'`); pairs whose actual target `I(t+h)` is missing are skipped rather than interpolated.
- Persistence baseline at every horizon `h` predicts `I(t)` (last observed value at origin `t`).

## 2. Performance by Forecast Horizon (Random Forest vs. Persistence)

| Horizon | Samples | RF MAE | Persist MAE | MAE Δ vs. Persist | RF RMSE | Persist RMSE | RF R² | Persist R² | RF MAPE (%) | Persist MAPE (%) |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **1h** | 3481 | 6.83 | 18.59 | +63.26% | 9.51 | 26.68 | 0.988 | 0.9059 | 1.24% | 3.41% |
| **6h** | 3471 | 22.16 | 98.23 | +77.44% | 28.74 | 119.72 | 0.8907 | -0.8965 | 4.04% | 18.28% |
| **12h** | 3459 | 26.04 | 129.0 | +79.81% | 32.73 | 147.64 | 0.8586 | -1.8781 | 4.72% | 23.39% |
| **24h** | 3435 | 18.26 | 9.38 | -94.67% | 23.07 | 12.45 | 0.9297 | 0.9796 | 3.28% | 1.7% |

*Units: MAE and RMSE in `gCO2eq/kWh`; positive `MAE Δ vs. Persist` indicates lower error than persistence.*

## 3. Temporal Stability Across Sequential Test Blocks (RF MAE / RMSE / R²)

| Block | Origin Range | 1h | 6h | 12h | 24h |
| :---: | --- | :---: | :---: | :---: | :---: |
| Block 1 | `2026-07-24 21:00:00` → `2026-09-11 05:00:00` | 5.12 / 6.83 / 0.9908 | 17.99 / 23.6 / 0.8897 | 22.77 / 29.41 / 0.8285 | 20.44 / 24.94 / 0.8776 |
| Block 2 | `2026-09-11 06:00:00` → `2026-10-29 14:00:00` | 6.49 / 9.21 / 0.9875 | 22.93 / 29.45 / 0.8713 | 26.52 / 32.57 / 0.8422 | 19.29 / 24.96 / 0.9086 |
| Block 3 | `2026-10-29 15:00:00` → `2026-12-18 22:00:00` | 8.87 / 11.84 / 0.9822 | 25.59 / 32.5 / 0.8664 | 28.89 / 35.94 / 0.8374 | 14.92 / 18.56 / 0.9564 |

## 4. Limitations

- **Proxy scope:** Reported errors measure forecasting performance on the All-India National Grid SCADA proxy paired with Chennai ERA5 weather, not a Tamil Nadu-only grid meter feed.
- **Persisted weather assumption:** Multi-hour backtests (`6h`, `12h`, `24h`) persist origin `temperature(t)` and `humidity(t)` to mirror production `GET` inference without leaking future weather.
- **Recursive compounding & 24h diurnal baseline:** Errors accumulate as predicted values feed back into lag and rolling features across longer horizons. At `24h`, the strong daily solar/demand cycle makes lag-24 persistence (`MAE 9.38`) outperform the recursively rolled 1-step Random Forest (`MAE 18.26 gCO2eq/kWh`); future work should consider direct multi-horizon models (separate models for 6h, 12h, and 24h).
- **Single model evaluation:** This backtest evaluates the saved production model on its chronological 20% hold-out without retraining.
