# CarbonWise AI: Rolling-Origin Validation of 50/50 24h Blend

- **Status:** Experimental evaluation only (**NO production files or artifacts modified**)
- **Blend Formula (Fixed, Untuned):** `0.50 * Direct RF 24h + 0.50 * Persistence I(t)`
- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)
- **Grid Scope Disclosure:** `IN_NATIONAL_GRID_PROXY` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)
- **Weather Location Disclosure:** Chennai, TN (13.11N, 80.25E) (point ERA5 reanalysis paired with national grid mix; no future weather used)
- **Preserved Production Training Boundary:** `target_timestamp <= 2026-07-24 21:00:00`, test origins `>= 2026-07-24 21:00:00`

## 1. Part 1 — Saved Production Model Hold-Out (5 Non-Overlapping Windows, Zero Retraining)

Total expected hours: `3507` | Valid samples: **`3435`** | Excluded (missing history or target): **`72`**

| Window | Valid / Excl | Persist MAE / RMSE / R² / MAPE | Direct RF MAE / RMSE / R² / MAPE | 50/50 Blend MAE / RMSE / R² / MAPE | Δ MAE vs. Persist | Δ RMSE vs. Persist | Blend Wins MAE / RMSE? | Hourly Win % |
| --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **W1 (Jul–Aug 2026)** | 915 / 0 | 10.27 / 13.5 / 0.9647 / 2.03% | 10.73 / 14.04 / 0.9618 / 2.14% | **10.05** / **13.2** / **0.9662** / **1.99%** | +2.14% | +2.22% | Yes / Yes | 53.11% |
| **W2 (Sep 2026)** | 720 / 0 | 9.95 / 13.27 / 0.9662 / 1.82% | 10.96 / 14.14 / 0.9617 / 2.01% | **10.14** / **13.26** / **0.9663** / **1.85%** | -1.91% | +0.08% | No / Yes | 46.11% |
| **W3 (Oct 2026)** | 744 / 0 | 8.13 / 10.52 / 0.9855 / 1.41% | 8.53 / 10.8 / 0.9847 / 1.48% | **8.11** / **10.33** / **0.986** / **1.41%** | +0.25% | +1.81% | Yes / Yes | 49.87% |
| **W4 (Nov 2026)** | 648 / 72 | 10.13 / 13.37 / 0.9785 / 1.72% | 9.99 / 12.82 / 0.9802 / 1.72% | **9.81** / **12.77** / **0.9804** / **1.67%** | +3.16% | +4.49% | Yes / Yes | 51.08% |
| **W5 (Dec 2026)** | 408 / 0 | 7.48 / 9.94 / 0.9861 / 1.26% | 8.02 / 10.29 / 0.9851 / 1.34% | **7.55** / **9.84** / **0.9864** / **1.27%** | -0.94% | +1.01% | No / Yes | 46.81% |

- **Part 1 Consistency:** Blend beat persistence on **`3 / 5`** windows by MAE and **`5 / 5`** windows by RMSE.

## 2. Part 2 — Seasonal Expanding-Window Walk-Forward (5 Non-Overlapping Windows, In-Memory Only)

Each fold trains a fresh temporary `RandomForestRegressor` strictly on `target_timestamp < window_start` (purged gap; zero future leakage) and discards it immediately after predicting that seasonal window. This tests full-year seasonality including pre-monsoon summer (`Feb–Apr 2026`).

Total expected hours: `9888` | Valid samples: **`9591`** | Excluded (missing history or target): **`297`**

| Seasonal Window | Train Rows | Valid / Excl | Persist MAE / RMSE / R² / MAPE | Direct RF MAE / RMSE / R² / MAPE | 50/50 Blend MAE / RMSE / R² / MAPE | Δ MAE vs. Persist | Δ RMSE vs. Persist | Blend Wins MAE / RMSE? | Hourly Win % |
| --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| **S1 (Nov 2025–Jan 2026, Winter)** | 7298 | 2136 / 72 | 9.48 / 12.5 / 0.97 / 1.54% | 10.77 / 13.93 / 0.9627 / 1.75% | **9.71** / **12.66** / **0.9692** / **1.58%** | -2.43% | -1.28% | No / No | 48.08% |
| **S2 (Feb–Apr 2026, Pre-Monsoon)** | 9434 | 2064 / 72 | 9.71 / 13.2 / 0.9756 / 1.64% | 9.53 / 12.87 / 0.9768 / 1.61% | **9.34** / **12.74** / **0.9773** / **1.58%** | +3.81% | +3.48% | Yes / Yes | 53.97% |
| **S3 (May–Jul 2026, Early Monsoon)** | 11498 | 2127 / 81 | 10.71 / 13.93 / 0.967 / 1.96% | 11.01 / 14.35 / 0.965 / 2.0% | **10.47** / **13.65** / **0.9683** / **1.91%** | +2.24% | +2.01% | Yes / Yes | 51.86% |
| **S4 (Aug–Oct 2026, Late/Post-Monsoon)** | 13625 | 2208 / 0 | 9.38 / 12.38 / 0.9772 / 1.74% | 10.01 / 12.99 / 0.975 / 1.87% | **9.37** / **12.24** / **0.9778** / **1.74%** | +0.11% | +1.13% | Yes / Yes | 49.09% |
| **S5 (Nov–Dec 2026, NE Monsoon/Winter)** | 15833 | 1056 / 72 | 9.11 / 12.16 / 0.9813 / 1.54% | 9.1 / 11.76 / 0.9825 / 1.54% | **8.91** / **11.7** / **0.9826** / **1.51%** | +2.20% | +3.78% | Yes / Yes | 50.47% |

- **Part 2 Consistency:** Blend beat persistence on **`4 / 5`** seasonal windows by MAE and **`4 / 5`** seasonal windows by RMSE.

*Units: MAE and RMSE in `gCO2eq/kWh`. Positive `Δ` means lower error than persistence.*

## 3. Verdict & Promotion Guidance

- **Hold-out windows (unmodified saved model):** MAE wins `3/5`, RMSE wins `5/5`.
- **Full-year seasonal walk-forward (in-memory):** MAE wins `4/5`, RMSE wins `4/5`.
- **Production status:** Blend was **NOT promoted automatically**. `predictor.py`, `api/app.py`, and all existing `saved_models/*.pkl` artifacts remain untouched.
