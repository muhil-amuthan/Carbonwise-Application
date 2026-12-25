# Saved Models Directory

This directory stores trained scikit-learn `1.9.0` Random Forest artifacts (`joblib` format) loaded by `prediction/predictor.py`.

## Production Artifacts

| File | Strategy | Horizon | Size | Role |
| --- | --- | :---: | :---: | --- |
| `random_forest_carbon.pkl` | recursive (1-step) | 1h (+ fallback) | 65.03 MB (uncompressed) | Primary recursive model (used for 1h and fallback) |
| `random_forest_carbon_6h.pkl` | direct | 6h | 17.00 MB | Promoted direct 6h horizon model |
| `random_forest_carbon_12h.pkl` | direct | 12h | 16.03 MB | Promoted direct 12h horizon model |
| `random_forest_carbon_24h.pkl` | direct | 24h | 15.48 MB | Used in validated 50/50 blend: `0.5 * direct_24h + 0.5 * I(t)` |
| `random_forest_carbon_1h.pkl` | direct | 1h | 18.41 MB | Evaluated; not promoted over recursive 1h (identical MAE 6.83) |

## Experimental Artifact

- `experimental/random_forest_carbon_24h_residual.pkl` (10.42 MB) — experimental residual model (not loaded in production).

## Artifact Storage & GitHub Note

- `random_forest_carbon.pkl` is 65.03 MB (above GitHub's 50 MB warning threshold, below the 100 MB hard limit).
- For long-term repo hygiene, track `*.pkl` via **Git LFS** or object storage (S3/R2/HF Hub) fetched during Docker build. Do **not** rewrite Git history or remove these files without updating the build/download pipeline.
- Do not manually edit model files.
