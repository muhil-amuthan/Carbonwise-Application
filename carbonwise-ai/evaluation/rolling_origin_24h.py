"""Rolling-origin validation of the fixed 50/50 Direct RF 24h + Persistence blend.

Part 1 (Primary — Unmodified Production Boundary):
    Splits the existing held-out direct 24h test period (2026-07-24 21:00 ->
    2026-12-17 23:00) into 5 non-overlapping calendar windows and evaluates:
      - Persistence I(t)
      - Direct RF 24h (saved_models/random_forest_carbon_24h.pkl, untouched)
      - Fixed 50/50 Direct RF + Persistence

Part 2 (Seasonal Check — Purged Expanding-Window Walk-Forward, In-Memory Only):
    Trains temporary in-memory Direct RF 24h models on strictly prior purged data
    (target_timestamp <= window_start) across 5 non-overlapping multi-season
    windows spanning Nov 2025 -> Dec 2026 (winter, pre-monsoon summer, monsoon,
    post-monsoon, early winter). No model is saved or promoted to production.

Zero modifications to datasets, predictor.py, api/app.py, or saved_models/*.pkl.
"""
import math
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
from evaluation.seasonal_baseline_24h import blend_50_50
from prediction.predictor import EXPECTED_FEATURES
from training.train_direct import (
    build_direct_horizon_frame,
    split_direct_horizon_purged,
)

HORIZON_HOURS = 24

# Non-overlapping calendar windows inside the existing held-out test set
HOLD_OUT_WINDOWS: List[Tuple[str, str, str]] = [
    ("W1 (Jul–Aug 2026)", "2026-07-24 21:00:00", "2026-08-31 23:00:00"),
    ("W2 (Sep 2026)", "2026-09-01 00:00:00", "2026-09-30 23:00:00"),
    ("W3 (Oct 2026)", "2026-10-01 00:00:00", "2026-10-31 23:00:00"),
    ("W4 (Nov 2026)", "2026-11-01 00:00:00", "2026-11-30 23:00:00"),
    ("W5 (Dec 2026)", "2026-12-01 00:00:00", "2026-12-17 23:00:00"),
]

# Non-overlapping full-year seasonal expanding-window walk-forward folds (in-memory only)
SEASONAL_WALKFORWARD_WINDOWS: List[Tuple[str, str, str]] = [
    ("S1 (Nov 2025–Jan 2026, Winter)", "2025-11-01 00:00:00", "2026-01-31 23:00:00"),
    ("S2 (Feb–Apr 2026, Pre-Monsoon)", "2026-02-01 00:00:00", "2026-04-30 23:00:00"),
    ("S3 (May–Jul 2026, Early Monsoon)", "2026-05-01 00:00:00", "2026-07-31 23:00:00"),
    ("S4 (Aug–Oct 2026, Late/Post-Monsoon)", "2026-08-01 00:00:00", "2026-10-31 23:00:00"),
    ("S5 (Nov–Dec 2026, NE Monsoon/Winter)", "2026-11-01 00:00:00", "2026-12-17 23:00:00"),
]


def validate_non_overlapping_windows(windows: Sequence[Tuple[str, str, str]]) -> None:
    """Verify windows are non-empty, chronologically ordered, and strictly non-overlapping."""
    if not windows:
        raise ValueError("Windows list must be non-empty.")
    prev_end: Optional[pd.Timestamp] = None
    for label, start_s, end_s in windows:
        start = pd.Timestamp(start_s)
        end = pd.Timestamp(end_s)
        if start > end:
            raise ValueError(f"Window '{label}' has start ({start}) > end ({end}).")
        if prev_end is not None and start <= prev_end:
            raise ValueError(
                f"Window '{label}' overlaps or precedes previous window end ({start} <= {prev_end})."
            )
        prev_end = end


def _pct_improvement(baseline_val: Optional[float], candidate_val: Optional[float]) -> Optional[float]:
    if baseline_val is None or candidate_val is None or baseline_val == 0.0:
        return None
    return round((baseline_val - candidate_val) / baseline_val * 100.0, 2)


def _evaluate_window_df(
    window_df: pd.DataFrame,
    label: str,
    window_start: str,
    window_end: str,
    expected_hours: int,
    extra: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    valid_df = window_df.dropna(
        subset=["actual_intensity", "direct_rf_24h", "persistence_i_t", "blend_50_50"]
    )
    n_valid = int(len(valid_df))
    excluded = int(expected_hours - n_valid)

    y_true = valid_df["actual_intensity"].to_numpy(dtype=float)
    per_p = valid_df["persistence_i_t"].to_numpy(dtype=float)
    dir_p = valid_df["direct_rf_24h"].to_numpy(dtype=float)
    bld_p = valid_df["blend_50_50"].to_numpy(dtype=float)

    per_m = compute_metrics(y_true, per_p)
    dir_m = compute_metrics(y_true, dir_p)
    bld_m = compute_metrics(y_true, bld_p)

    # Also compute mean paired |error| reduction (blend - persistence; negative = blend better)
    paired_diff = np.abs(bld_p - y_true) - np.abs(per_p - y_true)
    mean_abs_err_diff = round(float(np.mean(paired_diff)), 4) if n_valid > 0 else None
    hourly_blend_win_rate = (
        round(float(np.mean(np.abs(bld_p - y_true) < np.abs(per_p - y_true)) * 100.0), 2)
        if n_valid > 0
        else None
    )

    out: Dict[str, Any] = {
        "window": label,
        "origin_start": window_start,
        "origin_end": window_end,
        "expected_hourly_origins": int(expected_hours),
        "valid_samples": n_valid,
        "excluded_missing_history_or_target": max(excluded, 0),
        "actual_mean": round(float(np.mean(y_true)), 2) if n_valid > 0 else None,
        "actual_std": round(float(np.std(y_true)), 2) if n_valid > 0 else None,
        "persistence": per_m,
        "direct_rf": dir_m,
        "blend_50_50": bld_m,
        "blend_mae_delta_vs_persist_pct": _pct_improvement(per_m["MAE"], bld_m["MAE"]),
        "blend_rmse_delta_vs_persist_pct": _pct_improvement(per_m["RMSE"], bld_m["RMSE"]),
        "blend_mae_delta_vs_direct_pct": _pct_improvement(dir_m["MAE"], bld_m["MAE"]),
        "blend_beats_persist_mae": (
            bld_m["MAE"] < per_m["MAE"]
            if bld_m["MAE"] is not None and per_m["MAE"] is not None
            else None
        ),
        "blend_beats_persist_rmse": (
            bld_m["RMSE"] < per_m["RMSE"]
            if bld_m["RMSE"] is not None and per_m["RMSE"] is not None
            else None
        ),
        "mean_paired_ae_diff_blend_minus_persist": mean_abs_err_diff,
        "hourly_blend_win_rate_pct": hourly_blend_win_rate,
    }
    if extra:
        out.update(extra)
    return out


def _expected_hours_between(start_s: str, end_s: str) -> int:
    return int(len(pd.date_range(pd.Timestamp(start_s), pd.Timestamp(end_s), freq="h")))


def evaluate_holdout_rolling_windows(
    direct_comparison_csv: str,
    windows: Sequence[Tuple[str, str, str]] = HOLD_OUT_WINDOWS,
) -> Tuple[List[Dict[str, Any]], pd.DataFrame]:
    """Part 1: Split unmodified saved Direct RF 24h hold-out into non-overlapping windows."""
    validate_non_overlapping_windows(windows)
    if not os.path.exists(direct_comparison_csv):
        raise FileNotFoundError(f"Direct comparison CSV not found: {direct_comparison_csv}")

    raw = pd.read_csv(direct_comparison_csv)
    d24 = raw[raw["horizon_hours"] == HORIZON_HOURS].copy()
    if d24.empty:
        raise ValueError("No 24h rows found in direct_backtest_predictions.csv.")

    d24["origin_dt"] = pd.to_datetime(d24["origin_timestamp"])
    d24 = d24.sort_values("origin_dt").reset_index(drop=True)
    d24["direct_rf_24h"] = d24["direct_prediction"].astype(float)
    d24["persistence_i_t"] = d24["persistence_prediction"].astype(float)
    d24["blend_50_50"] = np.round(blend_50_50(d24["direct_rf_24h"], d24["persistence_i_t"]), 2)

    summaries: List[Dict[str, Any]] = []
    frames: List[pd.DataFrame] = []
    for label, start_s, end_s in windows:
        start_ts, end_ts = pd.Timestamp(start_s), pd.Timestamp(end_s)
        sub = d24[(d24["origin_dt"] >= start_ts) & (d24["origin_dt"] <= end_ts)].copy()
        exp_h = _expected_hours_between(start_s, end_s)
        summaries.append(_evaluate_window_df(sub, label, start_s, end_s, exp_h))
        if not sub.empty:
            out_sub = sub[
                [
                    "origin_timestamp",
                    "target_timestamp",
                    "actual_intensity",
                    "persistence_i_t",
                    "direct_rf_24h",
                    "blend_50_50",
                    "grid_scope",
                ]
            ].copy()
            out_sub.insert(0, "evaluation_mode", "saved_model_holdout")
            out_sub.insert(1, "window", label)
            frames.append(out_sub)

    pred_df = pd.concat(frames, ignore_index=True) if frames else pd.DataFrame()
    return summaries, pred_df


def evaluate_seasonal_walkforward(
    hourly_df: pd.DataFrame,
    windows: Sequence[Tuple[str, str, str]] = SEASONAL_WALKFORWARD_WINDOWS,
) -> Tuple[List[Dict[str, Any]], pd.DataFrame]:
    """Part 2: Purged expanding-window seasonal walk-forward (in-memory only, zero saved overwrite)."""
    validate_non_overlapping_windows(windows)
    features = list(EXPECTED_FEATURES)
    frame_24 = build_direct_horizon_frame(hourly_df, horizon_hours=HORIZON_HOURS, features=features)
    frame_24["origin_dt"] = pd.to_datetime(frame_24["timestamp"])
    frame_24["target_dt"] = pd.to_datetime(frame_24["target_timestamp"])

    grid_scope = (
        str(hourly_df["grid_scope"].dropna().iloc[0])
        if "grid_scope" in hourly_df.columns and hourly_df["grid_scope"].notna().any()
        else "unknown"
    )

    summaries: List[Dict[str, Any]] = []
    frames: List[pd.DataFrame] = []

    for label, start_s, end_s in windows:
        start_ts, end_ts = pd.Timestamp(start_s), pd.Timestamp(end_s)
        # Strict purged boundary: NO training target may exceed or equal window start_ts
        train_w, test_pool = split_direct_horizon_purged(
            frame_24,
            train_max_target_ts=start_ts - pd.Timedelta(hours=1),
            test_origin_start_ts=start_ts,
        )
        test_w = test_pool[test_pool["origin_dt"] <= end_ts].copy().reset_index(drop=True)
        if test_w.empty:
            continue

        # Leakage assertions per fold
        assert train_w["target_dt"].max() < test_w["origin_dt"].min()
        assert train_w["origin_dt"].max() < test_w["origin_dt"].min()

        model = RandomForestRegressor(
            n_estimators=150,
            max_depth=16,
            min_samples_split=5,
            random_state=42,
            n_jobs=-1,
        )
        model.fit(train_w[features], train_w["target_horizon"])
        direct_pred = np.asarray(model.predict(test_w[features]), dtype=float)
        persist_pred = test_w["intensity"].to_numpy(dtype=float)
        blend_pred = blend_50_50(direct_pred, persist_pred)

        out_sub = pd.DataFrame(
            {
                "evaluation_mode": "seasonal_expanding_walkforward_in_memory",
                "window": label,
                "origin_timestamp": test_w["origin_dt"].dt.strftime("%Y-%m-%d %H:%M:%S"),
                "target_timestamp": test_w["target_dt"].dt.strftime("%Y-%m-%d %H:%M:%S"),
                "actual_intensity": np.round(test_w["target_horizon"].to_numpy(dtype=float), 2),
                "persistence_i_t": np.round(persist_pred, 2),
                "direct_rf_24h": np.round(direct_pred, 2),
                "blend_50_50": np.round(blend_pred, 2),
                "grid_scope": grid_scope,
            }
        )
        exp_h = _expected_hours_between(start_s, end_s)
        summaries.append(
            _evaluate_window_df(
                out_sub,
                label,
                start_s,
                end_s,
                exp_h,
                extra={
                    "train_rows": int(len(train_w)),
                    "train_max_target_ts": str(train_w["target_dt"].max()),
                },
            )
        )
        frames.append(out_sub)

    pred_df = pd.concat(frames, ignore_index=True) if frames else pd.DataFrame()
    return summaries, pred_df


def run_rolling_origin_validation(
    dataset_path: Optional[str] = None,
    direct_comparison_csv: Optional[str] = None,
    train_ratio: float = DEFAULT_TRAIN_RATIO,
) -> Dict[str, Any]:
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    resolved_dataset = dataset_path or os.path.join(
        base_dir, "datasets", "carbon_intensity_hourly.csv"
    )
    resolved_direct_csv = direct_comparison_csv or os.path.join(
        base_dir, "evaluation", "direct_backtest_predictions.csv"
    )

    hourly_df = _prepare_hourly_grid(resolved_dataset)
    boundary = _derive_training_boundary(hourly_df, EXPECTED_FEATURES, train_ratio=train_ratio)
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

    holdout_windows, holdout_df = evaluate_holdout_rolling_windows(resolved_direct_csv)
    seasonal_windows, seasonal_df = evaluate_seasonal_walkforward(hourly_df)

    all_preds = pd.concat([holdout_df, seasonal_df], ignore_index=True)

    # Aggregate consistency statistics
    def _consistency(ws: List[Dict[str, Any]]) -> Dict[str, Any]:
        mae_wins = sum(1 for w in ws if w["blend_beats_persist_mae"] is True)
        rmse_wins = sum(1 for w in ws if w["blend_beats_persist_rmse"] is True)
        total = len(ws)
        total_valid = sum(w["valid_samples"] for w in ws)
        total_expected = sum(w["expected_hourly_origins"] for w in ws)
        total_excl = sum(w["excluded_missing_history_or_target"] for w in ws)
        return {
            "windows_total": total,
            "mae_wins": mae_wins,
            "rmse_wins": rmse_wins,
            "all_windows_beat_persist_mae": mae_wins == total and total > 0,
            "all_windows_beat_persist_rmse": rmse_wins == total and total > 0,
            "total_expected_hours": total_expected,
            "total_valid_samples": total_valid,
            "total_excluded": total_excl,
        }

    return {
        "boundary": boundary,
        "grid_scope": grid_scope,
        "weather_location": weather_location,
        "holdout_windows": holdout_windows,
        "holdout_consistency": _consistency(holdout_windows),
        "seasonal_windows": seasonal_windows,
        "seasonal_consistency": _consistency(seasonal_windows),
        "predictions_df": all_preds,
    }


def _fmt(val: Optional[float], suffix: str = "") -> str:
    return "N/A" if val is None else f"{val}{suffix}"


def _fmt_delta(val: Optional[float]) -> str:
    return "N/A" if val is None else f"{val:+.2f}%"


def build_rolling_summary_markdown(results: Dict[str, Any]) -> str:
    hc = results["holdout_consistency"]
    sc = results["seasonal_consistency"]
    b = results["boundary"]

    lines = [
        "# CarbonWise AI: Rolling-Origin Validation of 50/50 24h Blend",
        "",
        "- **Status:** Experimental evaluation only (**NO production files or artifacts modified**)",
        "- **Blend Formula (Fixed, Untuned):** `0.50 * Direct RF 24h + 0.50 * Persistence I(t)`",
        "- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)",
        f"- **Grid Scope Disclosure:** `{results['grid_scope']}` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)",
        f"- **Weather Location Disclosure:** {results['weather_location']} (point ERA5 reanalysis paired with national grid mix; no future weather used)",
        f"- **Preserved Production Training Boundary:** `target_timestamp <= {b['train_max_target_ts']}`, test origins `>= {b['test_start']}`",
        "",
        "## 1. Part 1 — Saved Production Model Hold-Out (5 Non-Overlapping Windows, Zero Retraining)",
        "",
        f"Total expected hours: `{hc['total_expected_hours']}` | Valid samples: **`{hc['total_valid_samples']}`** | Excluded (missing history or target): **`{hc['total_excluded']}`**",
        "",
        "| Window | Valid / Excl | Persist MAE / RMSE / R² / MAPE | Direct RF MAE / RMSE / R² / MAPE | 50/50 Blend MAE / RMSE / R² / MAPE | Δ MAE vs. Persist | Δ RMSE vs. Persist | Blend Wins MAE / RMSE? | Hourly Win % |",
        "| --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |",
    ]
    for w in results["holdout_windows"]:
        p, d, bl = w["persistence"], w["direct_rf"], w["blend_50_50"]
        lines.append(
            f"| **{w['window']}** | {w['valid_samples']} / {w['excluded_missing_history_or_target']} | "
            f"{p['MAE']} / {p['RMSE']} / {p['R2']} / {p['MAPE']}% | "
            f"{d['MAE']} / {d['RMSE']} / {d['R2']} / {d['MAPE']}% | "
            f"**{bl['MAE']}** / **{bl['RMSE']}** / **{bl['R2']}** / **{bl['MAPE']}%** | "
            f"{_fmt_delta(w['blend_mae_delta_vs_persist_pct'])} | "
            f"{_fmt_delta(w['blend_rmse_delta_vs_persist_pct'])} | "
            f"{'Yes' if w['blend_beats_persist_mae'] else 'No'} / {'Yes' if w['blend_beats_persist_rmse'] else 'No'} | "
            f"{_fmt(w['hourly_blend_win_rate_pct'], '%')} |"
        )

    lines.extend([
        "",
        f"- **Part 1 Consistency:** Blend beat persistence on **`{hc['mae_wins']} / {hc['windows_total']}`** windows by MAE and **`{hc['rmse_wins']} / {hc['windows_total']}`** windows by RMSE.",
        "",
        "## 2. Part 2 — Seasonal Expanding-Window Walk-Forward (5 Non-Overlapping Windows, In-Memory Only)",
        "",
        "Each fold trains a fresh temporary `RandomForestRegressor` strictly on `target_timestamp < window_start` (purged gap; zero future leakage) and discards it immediately after predicting that seasonal window. This tests full-year seasonality including pre-monsoon summer (`Feb–Apr 2026`).",
        "",
        f"Total expected hours: `{sc['total_expected_hours']}` | Valid samples: **`{sc['total_valid_samples']}`** | Excluded (missing history or target): **`{sc['total_excluded']}`**",
        "",
        "| Seasonal Window | Train Rows | Valid / Excl | Persist MAE / RMSE / R² / MAPE | Direct RF MAE / RMSE / R² / MAPE | 50/50 Blend MAE / RMSE / R² / MAPE | Δ MAE vs. Persist | Δ RMSE vs. Persist | Blend Wins MAE / RMSE? | Hourly Win % |",
        "| --- | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: | :---: |",
    ])
    for w in results["seasonal_windows"]:
        p, d, bl = w["persistence"], w["direct_rf"], w["blend_50_50"]
        lines.append(
            f"| **{w['window']}** | {w['train_rows']} | {w['valid_samples']} / {w['excluded_missing_history_or_target']} | "
            f"{p['MAE']} / {p['RMSE']} / {p['R2']} / {p['MAPE']}% | "
            f"{d['MAE']} / {d['RMSE']} / {d['R2']} / {d['MAPE']}% | "
            f"**{bl['MAE']}** / **{bl['RMSE']}** / **{bl['R2']}** / **{bl['MAPE']}%** | "
            f"{_fmt_delta(w['blend_mae_delta_vs_persist_pct'])} | "
            f"{_fmt_delta(w['blend_rmse_delta_vs_persist_pct'])} | "
            f"{'Yes' if w['blend_beats_persist_mae'] else 'No'} / {'Yes' if w['blend_beats_persist_rmse'] else 'No'} | "
            f"{_fmt(w['hourly_blend_win_rate_pct'], '%')} |"
        )

    lines.extend([
        "",
        f"- **Part 2 Consistency:** Blend beat persistence on **`{sc['mae_wins']} / {sc['windows_total']}`** seasonal windows by MAE and **`{sc['rmse_wins']} / {sc['windows_total']}`** seasonal windows by RMSE.",
        "",
        "*Units: MAE and RMSE in `gCO2eq/kWh`. Positive `Δ` means lower error than persistence.*",
        "",
        "## 3. Verdict & Promotion Guidance",
        "",
        f"- **Hold-out windows (unmodified saved model):** MAE wins `{hc['mae_wins']}/{hc['windows_total']}`, RMSE wins `{hc['rmse_wins']}/{hc['windows_total']}`.",
        f"- **Full-year seasonal walk-forward (in-memory):** MAE wins `{sc['mae_wins']}/{sc['windows_total']}`, RMSE wins `{sc['rmse_wins']}/{sc['windows_total']}`.",
        "- **Production status:** Blend was **NOT promoted automatically**. `predictor.py`, `api/app.py`, and all existing `saved_models/*.pkl` artifacts remain untouched.",
        "",
    ])
    return "\n".join(lines)


def save_rolling_outputs(
    results: Dict[str, Any],
    output_csv: Optional[str] = None,
    output_summary: Optional[str] = None,
) -> Tuple[str, str]:
    eval_dir = os.path.dirname(os.path.abspath(__file__))
    csv_path = output_csv or os.path.join(eval_dir, "rolling_origin_24h_predictions.csv")
    md_path = output_summary or os.path.join(eval_dir, "rolling_origin_24h_summary.md")

    os.makedirs(os.path.dirname(csv_path), exist_ok=True)
    os.makedirs(os.path.dirname(md_path), exist_ok=True)

    results["predictions_df"].to_csv(csv_path, index=False)
    with open(md_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(build_rolling_summary_markdown(results))
    return csv_path, md_path


if __name__ == "__main__":
    res = run_rolling_origin_validation()
    csv_out, md_out = save_rolling_outputs(res)
    print(build_rolling_summary_markdown(res))
    print(f"Saved CSV:     {csv_out} ({len(res['predictions_df'])} rows)")
    print(f"Saved summary: {md_out}")
