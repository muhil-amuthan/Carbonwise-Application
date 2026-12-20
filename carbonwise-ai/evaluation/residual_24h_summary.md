# CarbonWise AI: Experimental Residual 24h Model Report

- **Target:** `delta = intensity(t + 24) - intensity(t)`
- **Reconstruction:** `predicted_intensity = intensity(t) + predicted_delta`
- **Experimental Artifact:** `saved_models/experimental/random_forest_carbon_24h_residual.pkl` (9.94 MB; **NOT promoted to production**)
- **Production Artifacts:** `random_forest_carbon.pkl` and `random_forest_carbon_{1,6,12,24}h.pkl` (**unmodified**)
- **Grid Scope Disclosure:** `IN_NATIONAL_GRID_PROXY` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)
- **Weather Location Disclosure:** Chennai, TN (13.11N, 80.25E) (point ERA5 reanalysis paired with national grid mix)
- **Features Used (11, exact order):** `hour, day_of_week, month, is_weekend, temperature, humidity, intensity, intensity_lag_1, intensity_lag_6, intensity_lag_24, intensity_rolling_6h`

## 1. Exact Chronological Boundary (Matches Direct 24h)

- **Train rows:** `13455` (`2024-11-05 00:00:00` → `2026-07-23 21:00:00`)
- **Train max target timestamp:** `2026-07-24 21:00:00` (23h purged origin gap; zero overlap with test)
- **Test pairs (identical across all models):** `3435` (`2026-07-24 21:00:00` → `2026-12-17 23:00:00`)

## 2. Single-Model Comparison on 24-Hour Horizon

| Model | MAE | RMSE | R² | MAPE (%) | Δ MAE vs. Persistence | Δ MAE vs. Direct | Δ MAE vs. Recursive |
| --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **Residual RF 24h (experimental)** | 9.77 | 12.86 | 0.9782 | 1.78% | -4.16% | +0.71% | +46.50% |
| **Direct RF 24h (current)** | 9.84 | 12.78 | 0.9785 | 1.8% | -4.90% | +0.00% | +46.11% |
| **Recursive RF 24h (original)** | 18.26 | 23.07 | 0.9297 | 3.28% | -94.67% | -85.57% | +0.00% |
| **Persistence I(t)** | 9.38 | 12.45 | 0.9796 | 1.7% | +0.00% | +4.67% | +48.63% |

## 3. Fixed A-Priori Blend Experiments (No Test-Set Weight Tuning)

| Blend (Residual / Direct / Persistence) | MAE | RMSE | R² | MAPE (%) | Δ MAE vs. Persistence | Δ MAE vs. Direct |
| --- | :---: | :---: | :---: | :---: | :---: | :---: |
| **Blend Equal (1/3 Res + 1/3 Dir + 1/3 Per)** | 9.33 | 12.21 | 0.9803 | 1.69% | +0.53% | +5.18% |
| **Blend (0.50 Res + 0.50 Per)** | 9.29 | 12.22 | 0.9803 | 1.68% | +0.96% | +5.59% |
| **Blend (0.50 Dir + 0.50 Per)** | 9.31 | 12.19 | 0.9804 | 1.69% | +0.75% | +5.39% |
| **Blend (0.50 Res + 0.50 Dir)** | 9.65 | 12.58 | 0.9791 | 1.76% | -2.88% | +1.93% |

*Units: MAE and RMSE in `gCO2eq/kWh`; positive `Δ MAE` indicates lower error (improvement).*

## 4. Residual Delta-Target Diagnostics & Feature Importances

- **Predicting `delta = I(t+24) - I(t)` directly:** MAE = `9.77`, RMSE = `12.86`, R² = `-0.0687` (note: MAPE omitted/not meaningful near `delta = 0`).

| Feature | Importance |
| --- | :---: |
| `intensity` | 0.1489 |
| `intensity_lag_24` | 0.1417 |
| `intensity_lag_1` | 0.1063 |
| `intensity_rolling_6h` | 0.1024 |
| `temperature` | 0.1015 |
| `humidity` | 0.0962 |
| `intensity_lag_6` | 0.0927 |
| `month` | 0.0827 |
| `day_of_week` | 0.0700 |
| `hour` | 0.0478 |
| `is_weekend` | 0.0099 |

## 5. Promotion Decision

- **Residual RF beats Direct RF MAE?** Yes
- **Residual RF beats Persistence MAE?** No
- **Best fixed blend beats Persistence MAE?** Yes
- **Best single model by MAE:** `Persistence I(t)` (MAE `9.38`)
- **Best overall by MAE:** `Blend (0.50 Res + 0.50 Per)` (MAE `9.29`)
- **Action taken:** Production `prediction/predictor.py` was **NOT** modified automatically; all experimental artifacts remain isolated under `saved_models/experimental/` and `evaluation/`.
