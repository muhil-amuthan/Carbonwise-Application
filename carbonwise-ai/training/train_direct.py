"""Train and evaluate separate direct multi-horizon Random Forest models (1h, 6h, 12h, 24h).

Leaves saved_models/random_forest_carbon.pkl and datasets/carbon_intensity_hourly.csv
completely untouched. Uses a purged chronological target cutoff derived from the 1h
80/20 split boundary so NO training target timestamp ever enters the test period.
"""
import os
from datetime import timedelta
from typing import Any, Dict, List, Optional, Sequence, Tuple

import joblib
import numpy as np
import pandas as pd
from sklearn.ensemble import RandomForestRegressor

from evaluation.backtest import (
    DEFAULT_HORIZONS,
    DEFAULT_TRAIN_RATIO,
    _derive_training_boundary,
    _prepare_hourly_grid,
    compute_metrics,
    run_backtest,
)
from prediction.predictor import EXPECTED_FEATURES
from preprocessing.data_cleaner import FeatureEngineer

MODEL_FILENAMES: Dict[int, str] = {
    1: "random_forest_carbon_1h.pkl",
    6: "random_forest_carbon_6h.pkl",
    12: "random_forest_carbon_12h.pkl",
    24: "random_forest_carbon_24h.pkl",
}


def build_direct_horizon_frame(
    hourly_df: pd.DataFrame,
    horizon_hours: int,
    features: Sequence[str] = EXPECTED_FEATURES,
) -> pd.DataFrame:
    """Construct origin-time features paired with direct future target I(t + horizon_hours)."""
    if not isinstance(horizon_hours, int) or isinstance(horizon_hours, bool) or horizon_hours < 1:
        raise ValueError(f"horizon_hours must be a positive integer, got {horizon_hours}.")

    engineer = FeatureEngineer()
    df = engineer.create_time_features(hourly_df)
    df = engineer.create_lag_features(df)
    df["target_horizon"] = df["intensity"].shift(-horizon_hours)
    df["target_timestamp"] = pd.to_datetime(df["timestamp"]) + pd.Timedelta(hours=horizon_hours)
    usable = df.dropna(subset=list(features) + ["target_horizon"]).copy().reset_index(drop=True)
    return usable


def split_direct_horizon_purged(
    horizon_df: pd.DataFrame,
    train_max_target_ts: pd.Timestamp,
    test_origin_start_ts: pd.Timestamp,
) -> Tuple[pd.DataFrame, pd.DataFrame]:
    """Chronologically split a direct-horizon frame with strict purged target boundary.

    - Train: target_timestamp <= train_max_target_ts (zero target overlap with test!)
    - Test:  origin timestamp >= test_origin_start_ts
    """
    ts = pd.to_datetime(horizon_df["timestamp"])
    target_ts = pd.to_datetime(horizon_df["target_timestamp"])

    train_df = horizon_df[target_ts <= train_max_target_ts].copy().reset_index(drop=True)
    test_df = horizon_df[ts >= test_origin_start_ts].copy().reset_index(drop=True)

    if train_df.empty or test_df.empty:
        raise ValueError("Purged chronological split produced an empty train or test partition.")
    if pd.to_datetime(train_df["target_timestamp"]).max() >= pd.to_datetime(test_df["target_timestamp"]).min():
        raise AssertionError("Target timestamp overlap detected between train and test splits.")
    if pd.to_datetime(train_df["timestamp"]).max() >= pd.to_datetime(test_df["timestamp"]).min():
        raise AssertionError("Origin timestamp overlap detected between train and test splits.")
    return train_df, test_df


def train_and_evaluate_direct_models(
    dataset_path: Optional[str] = None,
    recursive_model_path: Optional[str] = None,
    model_dir: Optional[str] = None,
    horizons: Sequence[int] = DEFAULT_HORIZONS,
    train_ratio: float = DEFAULT_TRAIN_RATIO,
    save_models: bool = True,
) -> Dict[str, Any]:
    """Train separate direct RF models for each horizon and compare vs recursive & persistence."""
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    resolved_dataset = dataset_path or os.path.join(
        base_dir, "datasets", "carbon_intensity_hourly.csv"
    )
    resolved_recursive = recursive_model_path or os.path.join(
        base_dir, "saved_models", "random_forest_carbon.pkl"
    )
    resolved_model_dir = model_dir or os.path.join(base_dir, "saved_models")
    os.makedirs(resolved_model_dir, exist_ok=True)

    features = list(EXPECTED_FEATURES)
    hourly_df = _prepare_hourly_grid(resolved_dataset)
    boundary = _derive_training_boundary(hourly_df, features, train_ratio=train_ratio)
    train_max_target_ts = pd.Timestamp(boundary["train_max_target_ts"])
    test_origin_start_ts = pd.Timestamp(boundary["test_start"])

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

    # Evaluate existing recursive production model on the exact same held-out period
    rec_backtest = run_backtest(
        model_path=resolved_recursive,
        dataset_path=resolved_dataset,
        horizons=horizons,
        train_ratio=train_ratio,
    )
    rec_df = rec_backtest["predictions_df"]

    horizon_results: Dict[int, Dict[str, Any]] = {}
    comparison_rows: List[pd.DataFrame] = []
    saved_paths: Dict[int, str] = {}

    for h in sorted({int(x) for x in horizons}):
        h_df = build_direct_horizon_frame(hourly_df, horizon_hours=h, features=features)
        train_h, test_h = split_direct_horizon_purged(
            h_df,
            train_max_target_ts=train_max_target_ts,
            test_origin_start_ts=test_origin_start_ts,
        )

        X_train = train_h[features]
        y_train = train_h["target_horizon"]
        X_test = test_h[features]
        y_test = test_h["target_horizon"]

        model = RandomForestRegressor(
            n_estimators=150,
            max_depth=16,
            min_samples_split=5,
            random_state=42,
            n_jobs=-1,
        )
        model.fit(X_train, y_train)
        direct_preds = np.asarray(model.predict(X_test), dtype=float)

        # Align direct predictions with recursive & persistence on exact same (origin, target) pairs
        direct_eval = pd.DataFrame(
            {
                "origin_timestamp": pd.to_datetime(test_h["timestamp"]).dt.strftime("%Y-%m-%d %H:%M:%S"),
                "target_timestamp": pd.to_datetime(test_h["target_timestamp"]).dt.strftime("%Y-%m-%d %H:%M:%S"),
                "horizon_hours": h,
                "actual_intensity": np.round(y_test.to_numpy(dtype=float), 2),
                "direct_prediction": np.round(direct_preds, 2),
                "persistence_prediction": np.round(test_h["intensity"].to_numpy(dtype=float), 2),
            }
        )
        rec_h = rec_df[rec_df["horizon_hours"] == h][
            ["origin_timestamp", "target_timestamp", "predicted_intensity"]
        ].rename(columns={"predicted_intensity": "recursive_prediction"})

        merged = direct_eval.merge(
            rec_h, on=["origin_timestamp", "target_timestamp"], how="inner"
        )
        merged["direct_abs_error"] = (merged["direct_prediction"] - merged["actual_intensity"]).abs().round(2)
        merged["recursive_abs_error"] = (merged["recursive_prediction"] - merged["actual_intensity"]).abs().round(2)
        merged["persistence_abs_error"] = (merged["persistence_prediction"] - merged["actual_intensity"]).abs().round(2)
        merged["grid_scope"] = grid_scope
        comparison_rows.append(merged)

        direct_m = compute_metrics(merged["actual_intensity"], merged["direct_prediction"])
        rec_m = compute_metrics(merged["actual_intensity"], merged["recursive_prediction"])
        persist_m = compute_metrics(merged["actual_intensity"], merged["persistence_prediction"])

        mae_vs_rec = (
            round((rec_m["MAE"] - direct_m["MAE"]) / rec_m["MAE"] * 100.0, 2)
            if rec_m["MAE"] and direct_m["MAE"] is not None
            else None
        )
        mae_vs_persist = (
            round((persist_m["MAE"] - direct_m["MAE"]) / persist_m["MAE"] * 100.0, 2)
            if persist_m["MAE"] and direct_m["MAE"] is not None
            else None
        )

        # Save separate artifact (never overwrite random_forest_carbon.pkl)
        filename = MODEL_FILENAMES.get(h, f"random_forest_carbon_{h}h.pkl")
        out_path = os.path.join(resolved_model_dir, filename)
        if os.path.abspath(out_path) == os.path.abspath(resolved_recursive):
            raise RuntimeError("Refusing to overwrite the existing production model.")

        artifact = {
            "model": model,
            "features": features,
            "horizon_hours": h,
            "model_strategy": "direct",
            "train_rows": int(len(train_h)),
            "test_rows": int(len(merged)),
            "train_start": str(pd.to_datetime(train_h["timestamp"]).min()),
            "train_end": str(pd.to_datetime(train_h["timestamp"]).max()),
            "train_max_target_ts": str(pd.to_datetime(train_h["target_timestamp"]).max()),
            "test_start": str(merged["origin_timestamp"].min()),
            "test_end": str(merged["origin_timestamp"].max()),
            "grid_scope": grid_scope,
            "weather_location": weather_location,
        }
        if save_models:
            joblib.dump(artifact, out_path, compress=3)
            saved_paths[h] = out_path

        horizon_results[h] = {
            "horizon_hours": h,
            "artifact_path": out_path if save_models else None,
            "artifact_size_bytes": os.path.getsize(out_path) if save_models and os.path.exists(out_path) else None,
            "train_rows": int(len(train_h)),
            "purged_origin_gap_hours": int(h - 1),
            "train_end": str(pd.to_datetime(train_h["timestamp"]).max()),
            "train_max_target_ts": str(pd.to_datetime(train_h["target_timestamp"]).max()),
            "direct": direct_m,
            "recursive": rec_m,
            "persistence": persist_m,
            "mae_improvement_vs_recursive_pct": mae_vs_rec,
            "mae_improvement_vs_persistence_pct": mae_vs_persist,
            "beats_recursive_mae": direct_m["MAE"] < rec_m["MAE"],
            "beats_persistence_mae": direct_m["MAE"] < persist_m["MAE"],
        }

    comparison_df = pd.concat(comparison_rows, ignore_index=True)
    return {
        "features": features,
        "boundary": boundary,
        "grid_scope": grid_scope,
        "weather_location": weather_location,
        "saved_paths": saved_paths,
        "horizon_results": horizon_results,
        "comparison_df": comparison_df,
    }


def _fmt(val: Optional[float], suffix: str = "") -> str:
    return "N/A" if val is None else f"{val}{suffix}"


def build_comparison_markdown(results: Dict[str, Any]) -> str:
    b = results["boundary"]
    lines = [
        "# CarbonWise AI: Direct vs. Recursive Multi-Horizon Evaluation",
        "",
        f"- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)",
        f"- **Existing Production Baseline:** `saved_models/random_forest_carbon.pkl` (**unmodified**, recursive rollout)",
        f"- **Grid Scope Disclosure:** `{results['grid_scope']}` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)",
        f"- **Weather Location Disclosure:** {results['weather_location']} (point ERA5 reanalysis paired with national grid mix)",
        f"- **Features Used (11, exact order — unchanged):** `{', '.join(results['features'])}`",
        "",
        "## 1. Purged Chronological Split (Zero Target Overlap)",
        "",
        f"- **Global training target cutoff:** `target_timestamp <= {b['train_max_target_ts']}`",
        f"- **Held-out test origin start:** `origin_timestamp >= {b['test_start']}`",
        "- For each direct horizon `h`, training rows whose `t + h` target would fall past the cutoff are **purged** so no direct model ever sees a test-period label.",
        "- All three methods (Direct RF, Recursive RF, Persistence) are evaluated on the **exact inner-joined `(origin_timestamp, target_timestamp)` pairs**.",
        "",
        "| Horizon | Train Rows | Purged Origin Gap | Test Pairs | Direct Train Max Target |",
        "| :---: | :---: | :---: | :---: | --- |",
    ]
    for h in sorted(results["horizon_results"]):
        r = results["horizon_results"][h]
        lines.append(
            f"| **{h}h** | {r['train_rows']} | {r['purged_origin_gap_hours']}h | "
            f"{r['direct']['n_samples']} | `{r['train_max_target_ts']}` |"
        )

    lines.extend([
        "",
        "## 2. MAE / RMSE / R² / MAPE Comparison by Horizon",
        "",
        "| Horizon | Model | MAE | RMSE | R² | MAPE (%) | MAE Δ vs. Recursive | MAE Δ vs. Persistence |",
        "| :---: | --- | :---: | :---: | :---: | :---: | :---: | :---: |",
    ])
    for h in sorted(results["horizon_results"]):
        r = results["horizon_results"][h]
        d, rec, p = r["direct"], r["recursive"], r["persistence"]
        d_rec = f"{r['mae_improvement_vs_recursive_pct']:+.2f}%" if r["mae_improvement_vs_recursive_pct"] is not None else "N/A"
        d_per = f"{r['mae_improvement_vs_persistence_pct']:+.2f}%" if r["mae_improvement_vs_persistence_pct"] is not None else "N/A"
        lines.append(f"| **{h}h** | **Direct RF** | {_fmt(d['MAE'])} | {_fmt(d['RMSE'])} | {_fmt(d['R2'])} | {_fmt(d['MAPE'], '%')} | {d_rec} | {d_per} |")
        lines.append(f"| {h}h | Recursive RF | {_fmt(rec['MAE'])} | {_fmt(rec['RMSE'])} | {_fmt(rec['R2'])} | {_fmt(rec['MAPE'], '%')} | 0.00% | N/A |")
        lines.append(f"| {h}h | Persistence `I(t)` | {_fmt(p['MAE'])} | {_fmt(p['RMSE'])} | {_fmt(p['R2'])} | {_fmt(p['MAPE'], '%')} | N/A | 0.00% |")

    lines.extend([
        "",
        "*Units: MAE and RMSE in `gCO2eq/kWh`. Positive `MAE Δ` means lower error (improvement).*",
        "",
        "## 3. Saved Direct Artifacts",
        "",
        "| Horizon | Path | Size (MB) | Beats Recursive MAE? | Beats Persistence MAE? |",
        "| :---: | --- | :---: | :---: | :---: |",
    ])
    for h in sorted(results["horizon_results"]):
        r = results["horizon_results"][h]
        rel = os.path.basename(r["artifact_path"]) if r["artifact_path"] else "not saved"
        mb = f"{r['artifact_size_bytes'] / (1024 * 1024):.2f}" if r["artifact_size_bytes"] else "N/A"
        lines.append(
            f"| **{h}h** | `saved_models/{rel}` | {mb} | "
            f"{'Yes' if r['beats_recursive_mae'] else 'No'} | "
            f"{'Yes' if r['beats_persistence_mae'] else 'No'} |"
        )

    lines.extend([
        "",
        "## 4. Limitations & Notes",
        "",
        "- **Proxy scope:** Metrics reflect All-India National Grid SCADA generation mix paired with Chennai ERA5 weather, not a Tamil Nadu-only feed.",
        "- **No future weather used:** Direct models use only origin-time `temperature(t)` and `humidity(t)` (identical feature set to training; zero future-weather leakage).",
        "- **Model promotion rule:** `prediction/predictor.py` should only route horizons to direct models where actual backtesting proves improvement over recursive RF.",
        "",
    ])
    return "\n".join(lines)


def save_comparison_outputs(
    results: Dict[str, Any],
    output_csv: Optional[str] = None,
    output_summary: Optional[str] = None,
) -> Tuple[str, str]:
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    eval_dir = os.path.join(base_dir, "evaluation")
    os.makedirs(eval_dir, exist_ok=True)
    csv_path = output_csv or os.path.join(eval_dir, "direct_backtest_predictions.csv")
    md_path = output_summary or os.path.join(eval_dir, "direct_vs_recursive_summary.md")

    results["comparison_df"].to_csv(csv_path, index=False)
    with open(md_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(build_comparison_markdown(results))
    return csv_path, md_path


if __name__ == "__main__":
    res = train_and_evaluate_direct_models()
    csv_out, md_out = save_comparison_outputs(res)
    print(build_comparison_markdown(res))
    print(f"Saved comparison CSV:     {csv_out} ({len(res['comparison_df'])} rows)")
    print(f"Saved comparison summary: {md_out}")
