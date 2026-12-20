"""Experimental residual-based 24-hour CarbonWise Random Forest trainer & evaluator.

Predicts the 24-hour change:
    delta = intensity(t + 24) - intensity(t)
and reconstructs:
    predicted_intensity = intensity(t) + predicted_delta

Strictly experimental:
- Saves model artifact separately under saved_models/experimental/
- Leaves ALL existing production models, predictor.py, and datasets untouched.
- Uses the EXACT same purged chronological train/test boundaries as train_direct.py.
- Uses only fixed, a-priori blend weights (zero test-set weight tuning / leakage).
"""
import os
from typing import Any, Dict, List, Optional, Sequence, Tuple

import joblib
import numpy as np
import pandas as pd
from sklearn.ensemble import RandomForestRegressor

from evaluation.backtest import (
    DEFAULT_TRAIN_RATIO,
    _derive_training_boundary,
    _prepare_hourly_grid,
    compute_metrics,
)
from prediction.predictor import EXPECTED_FEATURES
from training.train_direct import (
    build_direct_horizon_frame,
    split_direct_horizon_purged,
)

HORIZON_HOURS = 24
EXPERIMENTAL_MODEL_FILENAME = "random_forest_carbon_24h_residual.pkl"

# Fixed a-priori simple blends (no test-set optimization / peeking)
FIXED_BLENDS: Dict[str, Tuple[float, float, float]] = {
    # label: (w_residual, w_direct, w_persistence)
    "Blend Equal (1/3 Res + 1/3 Dir + 1/3 Per)": (1.0 / 3.0, 1.0 / 3.0, 1.0 / 3.0),
    "Blend (0.50 Res + 0.50 Per)": (0.50, 0.00, 0.50),
    "Blend (0.50 Dir + 0.50 Per)": (0.00, 0.50, 0.50),
    "Blend (0.50 Res + 0.50 Dir)": (0.50, 0.50, 0.00),
}


def build_residual_24h_frame(
    hourly_df: pd.DataFrame,
    features: Sequence[str] = EXPECTED_FEATURES,
) -> pd.DataFrame:
    """Construct origin-time features paired with 24h delta target I(t+24) - I(t)."""
    df = build_direct_horizon_frame(hourly_df, horizon_hours=HORIZON_HOURS, features=features)
    df["actual_delta_24h"] = df["target_horizon"] - df["intensity"]
    return df


def reconstruct_from_delta(
    current_intensity: Sequence[float],
    predicted_delta: Sequence[float],
) -> np.ndarray:
    """Reconstruct I_hat(t+24) = I(t) + delta_hat(t -> t+24)."""
    cur = np.asarray(current_intensity, dtype=float)
    delta = np.asarray(predicted_delta, dtype=float)
    if cur.shape != delta.shape:
        raise ValueError(
            f"Shape mismatch: current_intensity {cur.shape} vs predicted_delta {delta.shape}."
        )
    if not (np.all(np.isfinite(cur)) and np.all(np.isfinite(delta))):
        raise ValueError("Non-finite values supplied to reconstruct_from_delta().")
    return cur + delta


def blend_predictions(
    residual_pred: Sequence[float],
    direct_pred: Sequence[float],
    persistence_pred: Sequence[float],
    weights: Tuple[float, float, float],
) -> np.ndarray:
    """Compute a convex linear blend of residual, direct, and persistence predictions."""
    w_res, w_dir, w_per = weights
    if not np.isclose(w_res + w_dir + w_per, 1.0, atol=1e-9):
        raise ValueError(f"Blend weights must sum to 1.0, got {weights}.")
    if min(weights) < 0.0:
        raise ValueError(f"Blend weights must be non-negative, got {weights}.")
    r = np.asarray(residual_pred, dtype=float)
    d = np.asarray(direct_pred, dtype=float)
    p = np.asarray(persistence_pred, dtype=float)
    if not (r.shape == d.shape == p.shape):
        raise ValueError("Prediction arrays must share identical shape.")
    return w_res * r + w_dir * d + w_per * p


def load_residual_artifact(model_path: str) -> Dict[str, Any]:
    """Load and validate an experimental residual 24h joblib artifact."""
    if not os.path.exists(model_path):
        raise FileNotFoundError(f"Experimental residual artifact not found: {model_path}")
    art = joblib.load(model_path)
    if not isinstance(art, dict):
        raise ValueError(f"Expected dict artifact, got {type(art).__name__}.")
    for key in ("model", "features", "horizon_hours", "model_strategy", "target_definition"):
        if key not in art:
            raise ValueError(f"Experimental artifact missing required key: '{key}'.")
    if not callable(getattr(art["model"], "predict", None)):
        raise ValueError("Artifact 'model' does not expose predict().")
    if list(art["features"]) != EXPECTED_FEATURES:
        raise ValueError(f"Unexpected features in artifact: {art['features']}.")
    if art["horizon_hours"] != HORIZON_HOURS:
        raise ValueError(f"Expected horizon_hours={HORIZON_HOURS}, got {art['horizon_hours']}.")
    if art["model_strategy"] != "direct_residual":
        raise ValueError(f"Expected model_strategy='direct_residual', got {art['model_strategy']}.")
    return art


def _pct_improvement(baseline_val: Optional[float], candidate_val: Optional[float]) -> Optional[float]:
    if baseline_val is None or candidate_val is None or baseline_val == 0.0:
        return None
    return round((baseline_val - candidate_val) / baseline_val * 100.0, 2)


def run_residual_24h_experiment(
    dataset_path: Optional[str] = None,
    direct_comparison_csv: Optional[str] = None,
    output_model_dir: Optional[str] = None,
    train_ratio: float = DEFAULT_TRAIN_RATIO,
    save_model: bool = True,
) -> Dict[str, Any]:
    """Train experimental residual 24h RF and compare on identical direct 24h test pairs."""
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    resolved_dataset = dataset_path or os.path.join(
        base_dir, "datasets", "carbon_intensity_hourly.csv"
    )
    resolved_direct_csv = direct_comparison_csv or os.path.join(
        base_dir, "evaluation", "direct_backtest_predictions.csv"
    )
    resolved_exp_dir = output_model_dir or os.path.join(
        base_dir, "saved_models", "experimental"
    )
    os.makedirs(resolved_exp_dir, exist_ok=True)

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

    frame_24 = build_residual_24h_frame(hourly_df, features=features)
    train_24, test_24 = split_direct_horizon_purged(
        frame_24,
        train_max_target_ts=train_max_target_ts,
        test_origin_start_ts=test_origin_start_ts,
    )

    model = RandomForestRegressor(
        n_estimators=150,
        max_depth=16,
        min_samples_split=5,
        random_state=42,
        n_jobs=-1,
    )
    model.fit(train_24[features], train_24["actual_delta_24h"])

    pred_delta = np.asarray(model.predict(test_24[features]), dtype=float)
    current_int = test_24["intensity"].to_numpy(dtype=float)
    reconstructed = reconstruct_from_delta(current_int, pred_delta)

    res_eval = pd.DataFrame(
        {
            "origin_timestamp": pd.to_datetime(test_24["timestamp"]).dt.strftime("%Y-%m-%d %H:%M:%S"),
            "target_timestamp": pd.to_datetime(test_24["target_timestamp"]).dt.strftime("%Y-%m-%d %H:%M:%S"),
            "current_intensity": np.round(current_int, 2),
            "actual_intensity": np.round(test_24["target_horizon"].to_numpy(dtype=float), 2),
            "actual_delta_24h": np.round(test_24["actual_delta_24h"].to_numpy(dtype=float), 2),
            "predicted_delta_24h": np.round(pred_delta, 2),
            "residual_prediction": np.round(reconstructed, 2),
        }
    )

    # Align on the exact 24h evaluation pairs saved by train_direct.py
    if not os.path.exists(resolved_direct_csv):
        raise FileNotFoundError(f"Direct comparison CSV not found: {resolved_direct_csv}")
    direct_all = pd.read_csv(resolved_direct_csv)
    direct_24 = direct_all[direct_all["horizon_hours"] == HORIZON_HOURS][
        [
            "origin_timestamp",
            "target_timestamp",
            "actual_intensity",
            "direct_prediction",
            "recursive_prediction",
            "persistence_prediction",
        ]
    ].rename(columns={"actual_intensity": "actual_intensity_ref"})

    merged = res_eval.merge(
        direct_24, on=["origin_timestamp", "target_timestamp"], how="inner"
    )
    if merged.empty:
        raise ValueError("No overlapping 24h test pairs found with direct_backtest_predictions.csv.")
    if not np.allclose(merged["actual_intensity"], merged["actual_intensity_ref"], atol=1e-6):
        raise AssertionError("Actual target mismatch between residual and direct 24h test pairs.")
    merged = merged.drop(columns=["actual_intensity_ref"])
    merged["grid_scope"] = grid_scope

    # Compute unblended model metrics
    y_true = merged["actual_intensity"].to_numpy(dtype=float)
    r_pred = merged["residual_prediction"].to_numpy(dtype=float)
    d_pred = merged["direct_prediction"].to_numpy(dtype=float)
    rec_pred = merged["recursive_prediction"].to_numpy(dtype=float)
    p_pred = merged["persistence_prediction"].to_numpy(dtype=float)

    metrics_table: List[Dict[str, Any]] = []
    persist_m = compute_metrics(y_true, p_pred)
    direct_m = compute_metrics(y_true, d_pred)
    rec_m = compute_metrics(y_true, rec_pred)
    res_m = compute_metrics(y_true, r_pred)

    for label, m in [
        ("Residual RF 24h (experimental)", res_m),
        ("Direct RF 24h (current)", direct_m),
        ("Recursive RF 24h (original)", rec_m),
        ("Persistence I(t)", persist_m),
    ]:
        metrics_table.append(
            {
                "model": label,
                **m,
                "mae_delta_vs_persistence_pct": _pct_improvement(persist_m["MAE"], m["MAE"]),
                "mae_delta_vs_direct_pct": _pct_improvement(direct_m["MAE"], m["MAE"]),
                "mae_delta_vs_recursive_pct": _pct_improvement(rec_m["MAE"], m["MAE"]),
            }
        )

    # Evaluate fixed a-priori blends (zero test-set peeking)
    blend_results: List[Dict[str, Any]] = []
    for label, weights in FIXED_BLENDS.items():
        b_pred = blend_predictions(r_pred, d_pred, p_pred, weights)
        col_key = (
            "blend_"
            + label.lower()
            .replace("blend", "")
            .replace("(", "")
            .replace(")", "")
            .replace("/", "of")
            .replace("+", "_")
            .replace(".", "")
            .replace(" ", "_")
            .strip("_")
        )
        while "__" in col_key:
            col_key = col_key.replace("__", "_")
        merged[col_key] = np.round(b_pred, 2)
        bm = compute_metrics(y_true, np.round(b_pred, 2))
        entry = {
            "model": label,
            "weights": {"residual": round(weights[0], 4), "direct": round(weights[1], 4), "persistence": round(weights[2], 4)},
            **bm,
            "mae_delta_vs_persistence_pct": _pct_improvement(persist_m["MAE"], bm["MAE"]),
            "mae_delta_vs_direct_pct": _pct_improvement(direct_m["MAE"], bm["MAE"]),
            "mae_delta_vs_recursive_pct": _pct_improvement(rec_m["MAE"], bm["MAE"]),
        }
        blend_results.append(entry)

    # Delta-target diagnostics
    delta_metrics = compute_metrics(merged["actual_delta_24h"], merged["predicted_delta_24h"])

    # Feature importances for interpretability
    feat_imp = {
        k: round(float(v), 4)
        for k, v in sorted(zip(features, model.feature_importances_), key=lambda x: -x[1])
    }

    artifact_path = os.path.join(resolved_exp_dir, EXPERIMENTAL_MODEL_FILENAME)
    if save_model:
        artifact = {
            "model": model,
            "features": features,
            "horizon_hours": HORIZON_HOURS,
            "model_strategy": "direct_residual",
            "target_definition": "intensity(t+24) - intensity(t)",
            "reconstruction_formula": "intensity(t) + predicted_delta",
            "experimental": True,
            "promoted_to_production": False,
            "train_rows": int(len(train_24)),
            "test_rows": int(len(merged)),
            "train_start": str(pd.to_datetime(train_24["timestamp"]).min()),
            "train_end": str(pd.to_datetime(train_24["timestamp"]).max()),
            "train_max_target_ts": str(pd.to_datetime(train_24["target_timestamp"]).max()),
            "test_start": str(merged["origin_timestamp"].min()),
            "test_end": str(merged["origin_timestamp"].max()),
            "grid_scope": grid_scope,
            "weather_location": weather_location,
        }
        joblib.dump(artifact, artifact_path, compress=3)

    best_single = min(metrics_table, key=lambda x: x["MAE"])
    best_overall = min(metrics_table + blend_results, key=lambda x: x["MAE"])
    residual_beats_persistence = res_m["MAE"] < persist_m["MAE"]
    residual_beats_direct = res_m["MAE"] < direct_m["MAE"]
    best_blend_beats_persistence = min(blend_results, key=lambda x: x["MAE"])["MAE"] < persist_m["MAE"]

    return {
        "features": features,
        "boundary": boundary,
        "train_rows": int(len(train_24)),
        "train_start": str(pd.to_datetime(train_24["timestamp"]).min()),
        "train_end": str(pd.to_datetime(train_24["timestamp"]).max()),
        "train_max_target_ts": str(pd.to_datetime(train_24["target_timestamp"]).max()),
        "test_pairs": int(len(merged)),
        "test_origin_start": str(merged["origin_timestamp"].min()),
        "test_origin_end": str(merged["origin_timestamp"].max()),
        "grid_scope": grid_scope,
        "weather_location": weather_location,
        "artifact_path": artifact_path if save_model else None,
        "artifact_size_bytes": os.path.getsize(artifact_path) if save_model and os.path.exists(artifact_path) else None,
        "metrics_table": metrics_table,
        "blend_results": blend_results,
        "delta_metrics": delta_metrics,
        "feature_importances": feat_imp,
        "best_single": best_single,
        "best_overall": best_overall,
        "residual_beats_persistence": residual_beats_persistence,
        "residual_beats_direct": residual_beats_direct,
        "best_blend_beats_persistence": best_blend_beats_persistence,
        "comparison_df": merged,
    }


def _fmt(val: Optional[float], suffix: str = "") -> str:
    return "N/A" if val is None else f"{val}{suffix}"


def _fmt_delta(val: Optional[float]) -> str:
    return "N/A" if val is None else f"{val:+.2f}%"


def build_residual_summary_markdown(results: Dict[str, Any]) -> str:
    mb = (
        f"{results['artifact_size_bytes'] / (1024 * 1024):.2f} MB"
        if results["artifact_size_bytes"]
        else "not saved"
    )
    lines = [
        "# CarbonWise AI: Experimental Residual 24h Model Report",
        "",
        "- **Target:** `delta = intensity(t + 24) - intensity(t)`",
        "- **Reconstruction:** `predicted_intensity = intensity(t) + predicted_delta`",
        f"- **Experimental Artifact:** `saved_models/experimental/{EXPERIMENTAL_MODEL_FILENAME}` ({mb}; **NOT promoted to production**)",
        "- **Production Artifacts:** `random_forest_carbon.pkl` and `random_forest_carbon_{1,6,12,24}h.pkl` (**unmodified**)",
        f"- **Grid Scope Disclosure:** `{results['grid_scope']}` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)",
        f"- **Weather Location Disclosure:** {results['weather_location']} (point ERA5 reanalysis paired with national grid mix)",
        f"- **Features Used (11, exact order):** `{', '.join(results['features'])}`",
        "",
        "## 1. Exact Chronological Boundary (Matches Direct 24h)",
        "",
        f"- **Train rows:** `{results['train_rows']}` (`{results['train_start']}` → `{results['train_end']}`)",
        f"- **Train max target timestamp:** `{results['train_max_target_ts']}` (23h purged origin gap; zero overlap with test)",
        f"- **Test pairs (identical across all models):** `{results['test_pairs']}` (`{results['test_origin_start']}` → `{results['test_origin_end']}`)",
        "",
        "## 2. Single-Model Comparison on 24-Hour Horizon",
        "",
        "| Model | MAE | RMSE | R² | MAPE (%) | Δ MAE vs. Persistence | Δ MAE vs. Direct | Δ MAE vs. Recursive |",
        "| --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: |",
    ]
    for row in results["metrics_table"]:
        lines.append(
            f"| **{row['model']}** | {_fmt(row['MAE'])} | {_fmt(row['RMSE'])} | {_fmt(row['R2'])} | "
            f"{_fmt(row['MAPE'], '%')} | {_fmt_delta(row['mae_delta_vs_persistence_pct'])} | "
            f"{_fmt_delta(row['mae_delta_vs_direct_pct'])} | {_fmt_delta(row['mae_delta_vs_recursive_pct'])} |"
        )

    lines.extend([
        "",
        "## 3. Fixed A-Priori Blend Experiments (No Test-Set Weight Tuning)",
        "",
        "| Blend (Residual / Direct / Persistence) | MAE | RMSE | R² | MAPE (%) | Δ MAE vs. Persistence | Δ MAE vs. Direct |",
        "| --- | :---: | :---: | :---: | :---: | :---: | :---: |",
    ])
    for row in results["blend_results"]:
        lines.append(
            f"| **{row['model']}** | {_fmt(row['MAE'])} | {_fmt(row['RMSE'])} | {_fmt(row['R2'])} | "
            f"{_fmt(row['MAPE'], '%')} | {_fmt_delta(row['mae_delta_vs_persistence_pct'])} | "
            f"{_fmt_delta(row['mae_delta_vs_direct_pct'])} |"
        )

    dm = results["delta_metrics"]
    lines.extend([
        "",
        "*Units: MAE and RMSE in `gCO2eq/kWh`; positive `Δ MAE` indicates lower error (improvement).*",
        "",
        "## 4. Residual Delta-Target Diagnostics & Feature Importances",
        "",
        f"- **Predicting `delta = I(t+24) - I(t)` directly:** MAE = `{dm['MAE']}`, RMSE = `{dm['RMSE']}`, R² = `{dm['R2']}` (note: MAPE omitted/not meaningful near `delta = 0`).",
        "",
        "| Feature | Importance |",
        "| --- | :---: |",
    ])
    for k, v in results["feature_importances"].items():
        lines.append(f"| `{k}` | {v:.4f} |")

    lines.extend([
        "",
        "## 5. Promotion Decision",
        "",
        f"- **Residual RF beats Direct RF MAE?** {'Yes' if results['residual_beats_direct'] else 'No'}",
        f"- **Residual RF beats Persistence MAE?** {'Yes' if results['residual_beats_persistence'] else 'No'}",
        f"- **Best fixed blend beats Persistence MAE?** {'Yes' if results['best_blend_beats_persistence'] else 'No'}",
        f"- **Best single model by MAE:** `{results['best_single']['model']}` (MAE `{results['best_single']['MAE']}`)",
        f"- **Best overall by MAE:** `{results['best_overall']['model']}` (MAE `{results['best_overall']['MAE']}`)",
        "- **Action taken:** Production `prediction/predictor.py` was **NOT** modified automatically; all experimental artifacts remain isolated under `saved_models/experimental/` and `evaluation/`.",
        "",
    ])
    return "\n".join(lines)


def save_residual_outputs(
    results: Dict[str, Any],
    output_csv: Optional[str] = None,
    output_summary: Optional[str] = None,
) -> Tuple[str, str]:
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    eval_dir = os.path.join(base_dir, "evaluation")
    os.makedirs(eval_dir, exist_ok=True)
    csv_path = output_csv or os.path.join(eval_dir, "residual_24h_predictions.csv")
    md_path = output_summary or os.path.join(eval_dir, "residual_24h_summary.md")

    results["comparison_df"].to_csv(csv_path, index=False)
    with open(md_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(build_residual_summary_markdown(results))
    return csv_path, md_path


if __name__ == "__main__":
    res = run_residual_24h_experiment()
    csv_out, md_out = save_residual_outputs(res)
    print(build_residual_summary_markdown(res))
    print(f"Saved residual CSV:     {csv_out} ({len(res['comparison_df'])} rows)")
    print(f"Saved residual summary: {md_out}")
