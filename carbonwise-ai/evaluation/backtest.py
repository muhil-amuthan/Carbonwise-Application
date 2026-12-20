"""Chronological, leak-free backtesting and horizon evaluation for CarbonWise AI.

Evaluates the saved production Random Forest artifact WITHOUT retraining or
modifying saved_models/random_forest_carbon.pkl or datasets/carbon_intensity_hourly.csv.
"""
import math
import os
from datetime import timedelta
from typing import Any, Dict, List, Optional, Sequence, Tuple

import joblib
import numpy as np
import pandas as pd

from prediction.predictor import EXPECTED_FEATURES, MIN_HISTORY_HOURS
from preprocessing.data_cleaner import DataCleaner, FeatureEngineer

DEFAULT_HORIZONS: Tuple[int, ...] = (1, 6, 12, 24)
DEFAULT_TRAIN_RATIO: float = 0.8


def chronological_split(
    df: pd.DataFrame,
    train_ratio: float = DEFAULT_TRAIN_RATIO,
    timestamp_col: str = "timestamp",
) -> Tuple[pd.DataFrame, pd.DataFrame]:
    """Split a time-ordered DataFrame chronologically with zero shuffling."""
    if not (0.0 < train_ratio < 1.0):
        raise ValueError(f"train_ratio must be strictly between 0 and 1, got {train_ratio}.")
    if timestamp_col not in df.columns:
        raise ValueError(f"Missing timestamp column: '{timestamp_col}'.")
    if df.empty:
        raise ValueError("Cannot split an empty DataFrame.")

    ordered = df.copy()
    ordered[timestamp_col] = pd.to_datetime(ordered[timestamp_col])
    if not ordered[timestamp_col].is_monotonic_increasing:
        raise ValueError("DataFrame must be sorted chronologically before splitting.")
    if ordered[timestamp_col].duplicated().any():
        raise ValueError("DataFrame contains duplicate timestamps.")

    split_idx = int(len(ordered) * train_ratio)
    if split_idx <= 0 or split_idx >= len(ordered):
        raise ValueError(
            f"Split index {split_idx} leaves an empty train or test partition "
            f"(len={len(ordered)}, train_ratio={train_ratio})."
        )

    train_df = ordered.iloc[:split_idx].copy().reset_index(drop=True)
    test_df = ordered.iloc[split_idx:].copy().reset_index(drop=True)

    if train_df[timestamp_col].max() >= test_df[timestamp_col].min():
        raise AssertionError("Chronological boundary violation detected.")
    return train_df, test_df


def compute_metrics(actual: Sequence[float], predicted: Sequence[float]) -> Dict[str, Any]:
    """Compute MAE, RMSE, R2, and MAPE with strict mathematical validity checks."""
    y_true = np.asarray(actual, dtype=float)
    y_pred = np.asarray(predicted, dtype=float)

    if y_true.shape != y_pred.shape:
        raise ValueError(f"Shape mismatch: actual {y_true.shape} vs predicted {y_pred.shape}.")

    finite_mask = np.isfinite(y_true) & np.isfinite(y_pred)
    excluded_nonfinite = int((~finite_mask).sum())
    y_true = y_true[finite_mask]
    y_pred = y_pred[finite_mask]

    n = int(len(y_true))
    if n == 0:
        return {
            "n_samples": 0,
            "excluded_nonfinite": excluded_nonfinite,
            "MAE": None,
            "RMSE": None,
            "R2": None,
            "MAPE": None,
            "mape_valid_samples": 0,
            "mape_excluded_zero_actual": 0,
        }

    errors = y_pred - y_true
    mae = float(np.mean(np.abs(errors)))
    rmse = float(np.sqrt(np.mean(errors ** 2)))

    # R2 is undefined when n < 2 or actual variance is zero
    ss_tot = float(np.sum((y_true - np.mean(y_true)) ** 2))
    if n >= 2 and ss_tot > 0.0:
        ss_res = float(np.sum(errors ** 2))
        r2: Optional[float] = round(1.0 - (ss_res / ss_tot), 4)
    else:
        r2 = None

    # MAPE is undefined at actual == 0
    nonzero_mask = y_true != 0.0
    mape_excluded_zero = int((~nonzero_mask).sum())
    mape_valid_n = int(nonzero_mask.sum())
    if mape_valid_n > 0:
        mape: Optional[float] = round(
            float(np.mean(np.abs((y_true[nonzero_mask] - y_pred[nonzero_mask]) / y_true[nonzero_mask])) * 100.0),
            2,
        )
    else:
        mape = None

    return {
        "n_samples": n,
        "excluded_nonfinite": excluded_nonfinite,
        "MAE": round(mae, 2),
        "RMSE": round(rmse, 2),
        "R2": r2,
        "MAPE": mape,
        "mape_valid_samples": mape_valid_n,
        "mape_excluded_zero_actual": mape_excluded_zero,
    }


def _load_artifact(model_path: str) -> Tuple[Any, List[str]]:
    if not os.path.exists(model_path):
        raise FileNotFoundError(f"Model artifact not found: {model_path}")
    artifact = joblib.load(model_path)
    if not isinstance(artifact, dict) or "model" not in artifact or "features" not in artifact:
        raise ValueError("Model artifact must be a dict containing 'model' and 'features'.")
    features = list(artifact["features"])
    if features != EXPECTED_FEATURES:
        raise ValueError(f"Unexpected feature list in artifact: {features}")
    return artifact["model"], features


def _prepare_hourly_grid(dataset_path: str) -> pd.DataFrame:
    if not os.path.exists(dataset_path):
        raise FileNotFoundError(f"Dataset not found: {dataset_path}")
    raw = pd.read_csv(dataset_path)
    required = {"timestamp", "intensity", "temperature", "humidity"}
    missing = required - set(raw.columns)
    if missing:
        raise ValueError(f"Dataset missing required columns: {sorted(missing)}")
    return DataCleaner().clean_carbon_data(raw)


def _derive_training_boundary(
    hourly_df: pd.DataFrame,
    features: List[str],
    train_ratio: float,
) -> Dict[str, Any]:
    """Reproduce train.py's exact chronological split boundary without retraining."""
    engineer = FeatureEngineer()
    feat_df = engineer.create_time_features(hourly_df)
    feat_df = engineer.create_lag_features(feat_df)
    feat_df = engineer.create_target(feat_df)
    usable = feat_df.dropna(subset=features + ["target_next_hour"]).reset_index(drop=True)

    train_df, test_df = chronological_split(usable, train_ratio=train_ratio)
    train_end_ts = pd.Timestamp(train_df["timestamp"].max())
    test_start_ts = pd.Timestamp(test_df["timestamp"].min())
    train_max_target_ts = train_end_ts + timedelta(hours=1)
    test_min_target_ts = test_start_ts + timedelta(hours=1)
    if test_min_target_ts <= train_max_target_ts:
        raise AssertionError("Target timestamp overlap detected between train and test splits.")

    return {
        "train_rows_1h": len(train_df),
        "test_rows_1h": len(test_df),
        "train_start": pd.Timestamp(train_df["timestamp"].min()),
        "train_end": train_end_ts,
        "train_max_target_ts": train_max_target_ts,
        "test_start": test_start_ts,
        "test_end": pd.Timestamp(test_df["timestamp"].max()),
        "usable_1h_rows": len(usable),
    }


def _collect_valid_origins(
    hourly_df: pd.DataFrame,
    min_origin_ts: pd.Timestamp,
) -> Tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray, List[pd.Timestamp]]:
    """Collect test-period origin indices where ONLY past/present inputs are valid.

    Strictly checks t-24..t intensity and t temperature/humidity so origin eligibility
    never depends on future observed target availability (no selection leakage).
    """
    intensities = hourly_df["intensity"].to_numpy(dtype=float)
    temps = hourly_df["temperature"].to_numpy(dtype=float)
    hums = hourly_df["humidity"].to_numpy(dtype=float)
    timestamps = pd.to_datetime(hourly_df["timestamp"]).tolist()

    origin_indices: List[int] = []
    histories: List[np.ndarray] = []
    origin_temps: List[float] = []
    origin_hums: List[float] = []
    origin_ts_list: List[pd.Timestamp] = []

    for idx in range(MIN_HISTORY_HOURS - 1, len(hourly_df)):
        ts = pd.Timestamp(timestamps[idx])
        if ts < min_origin_ts:
            continue
        window = intensities[idx - MIN_HISTORY_HOURS + 1 : idx + 1]
        if (
            np.all(np.isfinite(window))
            and math.isfinite(temps[idx])
            and math.isfinite(hums[idx])
        ):
            origin_indices.append(idx)
            histories.append(window.copy())
            origin_temps.append(float(temps[idx]))
            origin_hums.append(float(hums[idx]))
            origin_ts_list.append(ts)

    if not origin_indices:
        raise ValueError("No valid out-of-sample forecast origins found in test period.")

    return (
        np.asarray(origin_indices, dtype=int),
        np.vstack(histories),
        np.asarray(origin_temps, dtype=float),
        np.asarray(origin_hums, dtype=float),
        origin_ts_list,
    )


def _forecast_horizons_from_origins(
    model: Any,
    features: List[str],
    initial_histories: np.ndarray,
    origin_temps: np.ndarray,
    origin_hums: np.ndarray,
    origin_ts_list: List[pd.Timestamp],
    max_horizon: int,
) -> np.ndarray:
    """Vectorized leak-free recursive forecast matching CarbonPredictor.predict().

    Each origin uses only its own [t-24..t] intensity history, persisted origin
    weather (temp(t), hum(t)), and its own prior predictions for steps >= 2.
    """
    n_origins = initial_histories.shape[0]
    buffer = np.full((n_origins, MIN_HISTORY_HOURS + max_horizon), np.nan, dtype=float)
    buffer[:, :MIN_HISTORY_HOURS] = initial_histories

    origin_index = pd.DatetimeIndex(origin_ts_list)
    preds_by_horizon = np.full((n_origins, max_horizon), np.nan, dtype=float)

    for step in range(1, max_horizon + 1):
        step_ts = origin_index + pd.Timedelta(hours=step - 1)
        dow = step_ts.dayofweek.to_numpy(dtype=int)

        # Indices relative to current forecast origin T = t + (step - 1)h
        cur_col = step + MIN_HISTORY_HOURS - 2  # step=1 -> col 24 (t)
        values = {
            "hour": step_ts.hour.to_numpy(dtype=int),
            "day_of_week": dow,
            "month": step_ts.month.to_numpy(dtype=int),
            "is_weekend": (dow >= 5).astype(int),
            "temperature": origin_temps,
            "humidity": origin_hums,
            "intensity": buffer[:, cur_col],
            "intensity_lag_1": buffer[:, cur_col - 1],
            "intensity_lag_6": buffer[:, cur_col - 6],
            "intensity_lag_24": buffer[:, cur_col - 24],
            "intensity_rolling_6h": np.mean(buffer[:, cur_col - 6 : cur_col], axis=1),
        }

        X_batch = pd.DataFrame({col: values[col] for col in features})[features]
        step_preds = np.asarray(model.predict(X_batch), dtype=float)
        if not np.all(np.isfinite(step_preds)):
            raise ValueError(f"Model produced non-finite predictions at horizon {step}h.")

        buffer[:, cur_col + 1] = step_preds
        preds_by_horizon[:, step - 1] = step_preds

    return preds_by_horizon


def run_backtest(
    model_path: Optional[str] = None,
    dataset_path: Optional[str] = None,
    horizons: Sequence[int] = DEFAULT_HORIZONS,
    train_ratio: float = DEFAULT_TRAIN_RATIO,
    n_test_blocks: int = 3,
) -> Dict[str, Any]:
    """Run leak-free chronological backtesting across requested horizons."""
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    resolved_model_path = model_path or os.path.join(
        base_dir, "saved_models", "random_forest_carbon.pkl"
    )
    resolved_dataset_path = dataset_path or os.path.join(
        base_dir, "datasets", "carbon_intensity_hourly.csv"
    )

    clean_horizons = sorted({int(h) for h in horizons})
    if not clean_horizons or clean_horizons[0] < 1:
        raise ValueError(f"Horizons must be positive integers, got {horizons}.")
    max_horizon = clean_horizons[-1]

    model, features = _load_artifact(resolved_model_path)
    hourly_df = _prepare_hourly_grid(resolved_dataset_path)
    boundary = _derive_training_boundary(hourly_df, features, train_ratio=train_ratio)

    origin_indices, histories, origin_temps, origin_hums, origin_ts_list = (
        _collect_valid_origins(hourly_df, min_origin_ts=boundary["test_start"])
    )
    preds_matrix = _forecast_horizons_from_origins(
        model=model,
        features=features,
        initial_histories=histories,
        origin_temps=origin_temps,
        origin_hums=origin_hums,
        origin_ts_list=origin_ts_list,
        max_horizon=max_horizon,
    )

    intensities = hourly_df["intensity"].to_numpy(dtype=float)
    timestamps = pd.to_datetime(hourly_df["timestamp"]).tolist()
    grid_scope = (
        str(hourly_df["grid_scope"].dropna().iloc[0])
        if "grid_scope" in hourly_df.columns and hourly_df["grid_scope"].notna().any()
        else "unknown"
    )
    weather_location = (
        str(hourly_df["weather_location"].dropna().iloc[0])
        if "weather_location" in hourly_df.columns
        and hourly_df["weather_location"].notna().any()
        else "unknown"
    )

    # Sequential chronological blocks across the held-out test period for stability check
    n_origins = len(origin_indices)
    block_ids = np.floor(np.arange(n_origins) * n_test_blocks / n_origins).astype(int) + 1
    block_ids = np.clip(block_ids, 1, n_test_blocks)

    rows: List[Dict[str, Any]] = []
    for h in clean_horizons:
        for i in range(n_origins):
            target_idx = int(origin_indices[i]) + h
            if target_idx >= len(hourly_df):
                continue
            actual_val = float(intensities[target_idx])
            if not math.isfinite(actual_val):
                continue
            pred_val = float(preds_matrix[i, h - 1])
            persist_val = float(histories[i, -1])  # I(t) observed at forecast origin t
            err = pred_val - actual_val
            persist_err = persist_val - actual_val

            rows.append(
                {
                    "origin_timestamp": origin_ts_list[i].strftime("%Y-%m-%d %H:%M:%S"),
                    "target_timestamp": pd.Timestamp(timestamps[target_idx]).strftime("%Y-%m-%d %H:%M:%S"),
                    "horizon_hours": h,
                    "actual_intensity": round(actual_val, 2),
                    "predicted_intensity": round(pred_val, 2),
                    "persistence_prediction": round(persist_val, 2),
                    "error": round(err, 2),
                    "abs_error": round(abs(err), 2),
                    "persistence_error": round(persist_err, 2),
                    "persistence_abs_error": round(abs(persist_err), 2),
                    "test_block": int(block_ids[i]),
                    "grid_scope": grid_scope,
                }
            )

    eval_df = pd.DataFrame(rows)
    if eval_df.empty:
        raise ValueError("No valid (origin, target) evaluation pairs found.")

    # Horizon-level metrics
    horizon_results: Dict[int, Dict[str, Any]] = {}
    for h in clean_horizons:
        sub = eval_df[eval_df["horizon_hours"] == h]
        rf_m = compute_metrics(sub["actual_intensity"], sub["predicted_intensity"])
        base_m = compute_metrics(sub["actual_intensity"], sub["persistence_prediction"])

        mae_imp: Optional[float] = None
        rmse_imp: Optional[float] = None
        if base_m["MAE"] and rf_m["MAE"] is not None:
            mae_imp = round((base_m["MAE"] - rf_m["MAE"]) / base_m["MAE"] * 100.0, 2)
        if base_m["RMSE"] and rf_m["RMSE"] is not None:
            rmse_imp = round((base_m["RMSE"] - rf_m["RMSE"]) / base_m["RMSE"] * 100.0, 2)

        horizon_results[h] = {
            "horizon_hours": h,
            "random_forest": rf_m,
            "persistence_baseline": base_m,
            "mae_improvement_vs_persistence_pct": mae_imp,
            "rmse_improvement_vs_persistence_pct": rmse_imp,
            "origin_start": str(sub["origin_timestamp"].min()) if not sub.empty else None,
            "origin_end": str(sub["origin_timestamp"].max()) if not sub.empty else None,
            "target_start": str(sub["target_timestamp"].min()) if not sub.empty else None,
            "target_end": str(sub["target_timestamp"].max()) if not sub.empty else None,
        }

    # Sequential stability breakdown within the held-out test set
    block_results: List[Dict[str, Any]] = []
    for b in sorted(eval_df["test_block"].unique()):
        b_all = eval_df[eval_df["test_block"] == b]
        entry: Dict[str, Any] = {
            "test_block": int(b),
            "origin_start": str(b_all["origin_timestamp"].min()),
            "origin_end": str(b_all["origin_timestamp"].max()),
            "horizons": {},
        }
        for h in clean_horizons:
            bh = b_all[b_all["horizon_hours"] == h]
            if bh.empty:
                continue
            entry["horizons"][h] = {
                "random_forest": compute_metrics(bh["actual_intensity"], bh["predicted_intensity"]),
                "persistence_baseline": compute_metrics(bh["actual_intensity"], bh["persistence_prediction"]),
            }
        block_results.append(entry)

    return {
        "model_path": resolved_model_path,
        "dataset_path": resolved_dataset_path,
        "model_type": type(model).__name__,
        "features": features,
        "train_ratio": train_ratio,
        "horizons": clean_horizons,
        "boundary": boundary,
        "valid_test_origins": n_origins,
        "grid_scope": grid_scope,
        "weather_location": weather_location,
        "horizon_results": horizon_results,
        "block_results": block_results,
        "predictions_df": eval_df,
    }


def _fmt_metric(val: Optional[float], suffix: str = "") -> str:
    return "N/A" if val is None else f"{val}{suffix}"


def build_summary_markdown(results: Dict[str, Any]) -> str:
    b = results["boundary"]
    lines = [
        "# CarbonWise AI Backtest & Horizon Evaluation Summary",
        "",
        f"- **Model Evaluated:** `{results['model_type']}` (`saved_models/random_forest_carbon.pkl`, **not retrained or modified**)",
        f"- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)",
        f"- **Grid Scope Disclosure:** `{results['grid_scope']}` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)",
        f"- **Weather Location Disclosure:** {results['weather_location']} (point ERA5 reanalysis paired with national grid mix)",
        f"- **Features Used (11, exact order):** `{', '.join(results['features'])}`",
        "",
        "## 1. Chronological Split & Leakage-Prevention Audit",
        "",
        "| Partition | Rows (1h setup) | Timestamp Range | Note |",
        "| --- | :---: | --- | --- |",
        f"| **Train ({round(results['train_ratio']*100)}%)** | {b['train_rows_1h']} | `{b['train_start']}` → `{b['train_end']}` | Last training target timestamp: `{b['train_max_target_ts']}` |",
        f"| **Test ({round((1-results['train_ratio'])*100)}%)** | {b['test_rows_1h']} | `{b['test_start']}` → `{b['test_end']}` | Strict held-out origins (`{results['valid_test_origins']}` origins with full 25h history; origin eligibility independent of future target availability) |",
        "",
        "Safeguards enforced:",
        "- Strict chronological ordering — **no random shuffling**.",
        f"- Zero target overlap between train (`<= {b['train_max_target_ts']}`) and test (`>= {b['test_start'] + timedelta(hours=1)}`).",
        "- Each forecast origin `t` uses only observed intensities `I(t-24..t)`, observed `temperature(t)` / `humidity(t)` (persisted for steps `>= 2`; **no future weather peek**), and the model's own prior predictions for recursive steps `2..24`.",
        "- Missing hourly gaps are preserved (`freq='h'`); pairs whose actual target `I(t+h)` is missing are skipped rather than interpolated.",
        "- Persistence baseline at every horizon `h` predicts `I(t)` (last observed value at origin `t`).",
        "",
        "## 2. Performance by Forecast Horizon (Random Forest vs. Persistence)",
        "",
        "| Horizon | Samples | RF MAE | Persist MAE | MAE Δ vs. Persist | RF RMSE | Persist RMSE | RF R² | Persist R² | RF MAPE (%) | Persist MAPE (%) |",
        "| :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |",
    ]

    for h in results["horizons"]:
        r = results["horizon_results"][h]
        rf = r["random_forest"]
        bl = r["persistence_baseline"]
        mae_imp = (
            f"{r['mae_improvement_vs_persistence_pct']:+.2f}%"
            if r["mae_improvement_vs_persistence_pct"] is not None
            else "N/A"
        )
        lines.append(
            f"| **{h}h** | {rf['n_samples']} | {_fmt_metric(rf['MAE'])} | {_fmt_metric(bl['MAE'])} | "
            f"{mae_imp} | {_fmt_metric(rf['RMSE'])} | {_fmt_metric(bl['RMSE'])} | "
            f"{_fmt_metric(rf['R2'])} | {_fmt_metric(bl['R2'])} | "
            f"{_fmt_metric(rf['MAPE'], '%')} | {_fmt_metric(bl['MAPE'], '%')} |"
        )

    lines.extend([
        "",
        "*Units: MAE and RMSE in `gCO2eq/kWh`; positive `MAE Δ vs. Persist` indicates lower error than persistence.*",
        "",
        "## 3. Temporal Stability Across Sequential Test Blocks (RF MAE / RMSE / R²)",
        "",
    ])
    header = "| Block | Origin Range | " + " | ".join(f"{h}h" for h in results["horizons"]) + " |"
    sep = "| :---: | --- | " + " | ".join(":---:" for _ in results["horizons"]) + " |"
    lines.extend([header, sep])
    for blk in results["block_results"]:
        cells = []
        for h in results["horizons"]:
            hm = blk["horizons"].get(h)
            if hm is None:
                cells.append("N/A")
            else:
                rf = hm["random_forest"]
                cells.append(f"{rf['MAE']} / {rf['RMSE']} / {rf['R2']}")
        lines.append(
            f"| Block {blk['test_block']} | `{blk['origin_start']}` → `{blk['origin_end']}` | "
            + " | ".join(cells)
            + " |"
        )

    h24 = results["horizon_results"].get(24)
    if (
        h24 is not None
        and h24["random_forest"]["MAE"] is not None
        and h24["persistence_baseline"]["MAE"] is not None
        and h24["persistence_baseline"]["MAE"] < h24["random_forest"]["MAE"]
    ):
        diurnal_note = (
            f"At `24h`, the strong daily solar/demand cycle makes lag-24 persistence "
            f"(`MAE {h24['persistence_baseline']['MAE']}`) outperform the recursively rolled "
            f"1-step Random Forest (`MAE {h24['random_forest']['MAE']} gCO2eq/kWh`); "
            f"future work should consider direct multi-horizon models (separate models for 6h, 12h, and 24h)."
        )
    else:
        diurnal_note = (
            "Consider direct multi-horizon models if longer-horizon drift grows relative to persistence."
        )

    lines.extend([
        "",
        "## 4. Limitations",
        "",
        "- **Proxy scope:** Reported errors measure forecasting performance on the All-India National Grid SCADA proxy paired with Chennai ERA5 weather, not a Tamil Nadu-only grid meter feed.",
        "- **Persisted weather assumption:** Multi-hour backtests (`6h`, `12h`, `24h`) persist origin `temperature(t)` and `humidity(t)` to mirror production `GET` inference without leaking future weather.",
        f"- **Recursive compounding & 24h diurnal baseline:** Errors accumulate as predicted values feed back into lag and rolling features across longer horizons. {diurnal_note}",
        "- **Single model evaluation:** This backtest evaluates the saved production model on its chronological 20% hold-out without retraining.",
        "",
    ])
    return "\n".join(lines)


def save_backtest_outputs(
    results: Dict[str, Any],
    output_csv: Optional[str] = None,
    output_summary: Optional[str] = None,
) -> Tuple[str, str]:
    eval_dir = os.path.dirname(os.path.abspath(__file__))
    csv_path = output_csv or os.path.join(eval_dir, "backtest_predictions.csv")
    summary_path = output_summary or os.path.join(eval_dir, "backtest_summary.md")

    os.makedirs(os.path.dirname(csv_path), exist_ok=True)
    os.makedirs(os.path.dirname(summary_path), exist_ok=True)

    results["predictions_df"].to_csv(csv_path, index=False)
    with open(summary_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(build_summary_markdown(results))
    return csv_path, summary_path


if __name__ == "__main__":
    res = run_backtest()
    csv_out, md_out = save_backtest_outputs(res)
    print(build_summary_markdown(res))
    print(f"Saved actual-vs-predicted CSV: {csv_out} ({len(res['predictions_df'])} rows)")
    print(f"Saved evaluation summary:      {md_out}")
