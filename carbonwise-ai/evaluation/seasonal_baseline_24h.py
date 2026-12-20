"""Experimental evaluation of seasonal persistence baselines for 24-hour forecasting.

Compares on the exact held-out test origins from evaluation/direct_backtest_predictions.csv
(zero modifications to production code, saved models, or original dataset):

- Current persistence:                  I(t)                [origin time]
- Previous-day same-hour persistence:   I(target - 24h)     [== I(t) for 24h horizon]
- Previous-week same-hour persistence:  I(target - 168h)    [== I(t - 144h)]
- Direct RF 24h:                        saved direct_prediction from direct_backtest_predictions.csv
- Fixed 50/50 Direct RF + each persistence baseline.
"""
import os
from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np
import pandas as pd

from evaluation.backtest import _prepare_hourly_grid, compute_metrics

HORIZON_HOURS = 24
PREV_DAY_OFFSET_FROM_TARGET = 24
PREV_WEEK_OFFSET_FROM_TARGET = 168  # target - 168h == (origin + 24h) - 168h == origin - 144h


def lookup_historical_intensity(
    hourly_df: pd.DataFrame,
    target_timestamps: Sequence[Any],
    lookback_hours: int,
) -> Tuple[np.ndarray, np.ndarray]:
    """Look up exact intensity at (target_timestamp - lookback_hours) on an hourly grid.

    Returns (values, lookup_timestamps). Missing timestamps yield NaN with NO
    interpolation or substitution from neighboring hours.
    """
    if not isinstance(lookback_hours, int) or isinstance(lookback_hours, bool) or lookback_hours < 0:
        raise ValueError(f"lookback_hours must be a non-negative integer, got {lookback_hours}.")

    ts_col = pd.to_datetime(hourly_df["timestamp"])
    if ts_col.duplicated().any():
        raise ValueError("hourly_df contains duplicate timestamps.")

    series = pd.Series(
        pd.to_numeric(hourly_df["intensity"], errors="coerce").to_numpy(dtype=float),
        index=ts_col,
    ).sort_index()

    targets = pd.DatetimeIndex(pd.to_datetime(list(target_timestamps)))
    lookup_ts = targets - pd.Timedelta(hours=lookback_hours)
    reindexed = series.reindex(lookup_ts)
    return reindexed.to_numpy(dtype=float), lookup_ts.to_numpy()


def blend_50_50(pred_a: Sequence[float], pred_b: Sequence[float]) -> np.ndarray:
    """Compute exact 50/50 blend; preserves NaN wherever either input is NaN."""
    a = np.asarray(pred_a, dtype=float)
    b = np.asarray(pred_b, dtype=float)
    if a.shape != b.shape:
        raise ValueError(f"Shape mismatch in blend_50_50: {a.shape} vs {b.shape}.")
    return 0.5 * a + 0.5 * b


def _pct_improvement(baseline_mae: Optional[float], candidate_mae: Optional[float]) -> Optional[float]:
    if baseline_mae is None or candidate_mae is None or baseline_mae == 0.0:
        return None
    return round((baseline_mae - candidate_mae) / baseline_mae * 100.0, 2)


def run_seasonal_baseline_evaluation(
    dataset_path: Optional[str] = None,
    direct_comparison_csv: Optional[str] = None,
) -> Dict[str, Any]:
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    resolved_dataset = dataset_path or os.path.join(
        base_dir, "datasets", "carbon_intensity_hourly.csv"
    )
    resolved_direct_csv = direct_comparison_csv or os.path.join(
        base_dir, "evaluation", "direct_backtest_predictions.csv"
    )

    if not os.path.exists(resolved_direct_csv):
        raise FileNotFoundError(f"Direct comparison CSV not found: {resolved_direct_csv}")

    hourly_df = _prepare_hourly_grid(resolved_dataset)
    direct_all = pd.read_csv(resolved_direct_csv)
    d24 = direct_all[direct_all["horizon_hours"] == HORIZON_HOURS].copy().reset_index(drop=True)
    if d24.empty:
        raise ValueError("No 24-hour evaluation rows found in direct_backtest_predictions.csv.")

    origin_ts = pd.to_datetime(d24["origin_timestamp"])
    target_ts = pd.to_datetime(d24["target_timestamp"])
    if not (target_ts - origin_ts == pd.Timedelta(hours=HORIZON_HOURS)).all():
        raise AssertionError("Every 24h evaluation row must satisfy target_timestamp == origin + 24h.")

    # Exact historical lookups strictly relative to target_timestamp (all <= origin_timestamp!)
    curr_vals, curr_lookup_ts = lookup_historical_intensity(hourly_df, origin_ts, lookback_hours=0)
    prev_day_vals, prev_day_lookup_ts = lookup_historical_intensity(
        hourly_df, target_ts, lookback_hours=PREV_DAY_OFFSET_FROM_TARGET
    )
    prev_week_vals, prev_week_lookup_ts = lookup_historical_intensity(
        hourly_df, target_ts, lookback_hours=PREV_WEEK_OFFSET_FROM_TARGET
    )

    # Leakage assertion: every lookup timestamp must be <= origin_timestamp
    assert (pd.DatetimeIndex(curr_lookup_ts) <= pd.DatetimeIndex(origin_ts)).all()
    assert (pd.DatetimeIndex(prev_day_lookup_ts) <= pd.DatetimeIndex(origin_ts)).all()
    assert (pd.DatetimeIndex(prev_week_lookup_ts) <= pd.DatetimeIndex(origin_ts)).all()
    # Algebraic identity for 24h horizon: target - 24h == origin, target - 168h == origin - 144h
    assert (pd.DatetimeIndex(prev_day_lookup_ts) == pd.DatetimeIndex(origin_ts)).all()
    assert (
        pd.DatetimeIndex(prev_week_lookup_ts)
        == pd.DatetimeIndex(origin_ts) - pd.Timedelta(hours=144)
    ).all()

    direct_vals = d24["direct_prediction"].to_numpy(dtype=float)
    actual_vals = d24["actual_intensity"].to_numpy(dtype=float)
    saved_persist_vals = d24["persistence_prediction"].to_numpy(dtype=float)

    # Verify exact match with saved persistence baseline (rounding to 2 decimals matches CSV)
    curr_round = np.round(curr_vals, 2)
    prev_day_round = np.round(prev_day_vals, 2)
    prev_week_round = np.round(prev_week_vals, 2)
    if not np.allclose(curr_round, saved_persist_vals, atol=1e-6, equal_nan=False):
        raise AssertionError("Current persistence lookup does not match saved persistence_prediction.")
    if not np.allclose(curr_round, prev_day_round, atol=1e-6, equal_nan=True):
        raise AssertionError("prev_day_same_hour must equal current persistence for 24h horizon.")

    blend_dir_curr = blend_50_50(direct_vals, curr_round)
    blend_dir_prev_day = blend_50_50(direct_vals, prev_day_round)
    blend_dir_prev_week = blend_50_50(direct_vals, prev_week_round)

    eval_df = pd.DataFrame(
        {
            "origin_timestamp": d24["origin_timestamp"],
            "target_timestamp": d24["target_timestamp"],
            "prev_week_lookup_timestamp": pd.DatetimeIndex(prev_week_lookup_ts).strftime("%Y-%m-%d %H:%M:%S"),
            "actual_intensity": actual_vals,
            "direct_rf_24h": direct_vals,
            "persistence_current_t": curr_round,
            "persistence_prev_day_t": prev_day_round,
            "persistence_prev_week_t_minus_144h": prev_week_round,
            "blend_50_direct_current": np.round(blend_dir_curr, 2),
            "blend_50_direct_prev_day": np.round(blend_dir_prev_day, 2),
            "blend_50_direct_prev_week": np.round(blend_dir_prev_week, 2),
            "prev_week_history_available": np.isfinite(prev_week_round),
            "grid_scope": d24["grid_scope"],
        }
    )

    total_origins = int(len(eval_df))
    models_spec: List[Tuple[str, str]] = [
        ("Current persistence I(t)", "persistence_current_t"),
        ("Prev-day same-hour I(target-24h) = I(t)", "persistence_prev_day_t"),
        ("Prev-week same-hour I(target-168h) = I(t-144h)", "persistence_prev_week_t_minus_144h"),
        ("Direct RF 24h", "direct_rf_24h"),
        ("50/50 Direct RF + Current I(t)", "blend_50_direct_current"),
        ("50/50 Direct RF + Prev-day I(target-24h)", "blend_50_direct_prev_day"),
        ("50/50 Direct RF + Prev-week I(t-144h)", "blend_50_direct_prev_week"),
    ]

    # 1. All-available metrics per baseline (explicitly tracking excluded origins!)
    availability_results: List[Dict[str, Any]] = []
    for label, col in models_spec:
        vals = eval_df[col].to_numpy(dtype=float)
        valid_mask = np.isfinite(actual_vals) & np.isfinite(vals)
        excluded_missing = int((~valid_mask).sum())
        m = compute_metrics(actual_vals[valid_mask], vals[valid_mask])
        availability_results.append(
            {
                "model": label,
                "column": col,
                "total_origins": total_origins,
                "excluded_missing_history": excluded_missing,
                **m,
            }
        )

    # 2. Strict common-origin intersection (100% identical test origins across ALL baselines)
    common_mask = np.isfinite(actual_vals)
    for _, col in models_spec:
        common_mask &= np.isfinite(eval_df[col].to_numpy(dtype=float))
    common_df = eval_df[common_mask].copy().reset_index(drop=True)
    common_count = int(len(common_df))
    common_excluded = total_origins - common_count

    common_actual = common_df["actual_intensity"].to_numpy(dtype=float)
    base_curr_m = compute_metrics(common_actual, common_df["persistence_current_t"].to_numpy(dtype=float))
    base_dir_m = compute_metrics(common_actual, common_df["direct_rf_24h"].to_numpy(dtype=float))

    common_results: List[Dict[str, Any]] = []
    for label, col in models_spec:
        cm = compute_metrics(common_actual, common_df[col].to_numpy(dtype=float))
        common_results.append(
            {
                "model": label,
                "column": col,
                **cm,
                "mae_delta_vs_current_persist_pct": _pct_improvement(base_curr_m["MAE"], cm["MAE"]),
                "mae_delta_vs_direct_pct": _pct_improvement(base_dir_m["MAE"], cm["MAE"]),
            }
        )

    grid_scope = str(d24["grid_scope"].iloc[0]) if "grid_scope" in d24.columns else "unknown"
    weather_location = (
        str(hourly_df["weather_location"].dropna().iloc[0])
        if "weather_location" in hourly_df.columns
        and hourly_df["weather_location"].notna().any()
        else "unknown"
    )

    missing_prev_week_dates = sorted(
        pd.to_datetime(eval_df.loc[~eval_df["prev_week_history_available"], "prev_week_lookup_timestamp"])
        .dt.strftime("%Y-%m-%d")
        .unique()
        .tolist()
    )

    best_common = min(common_results, key=lambda x: x["MAE"])
    return {
        "total_origins": total_origins,
        "origin_start": str(d24["origin_timestamp"].min()),
        "origin_end": str(d24["origin_timestamp"].max()),
        "target_start": str(d24["target_timestamp"].min()),
        "target_end": str(d24["target_timestamp"].max()),
        "common_count": common_count,
        "common_excluded": common_excluded,
        "missing_prev_week_dates": missing_prev_week_dates,
        "availability_results": availability_results,
        "common_results": common_results,
        "best_common": best_common,
        "current_persist_common_mae": base_curr_m["MAE"],
        "direct_common_mae": base_dir_m["MAE"],
        "grid_scope": grid_scope,
        "weather_location": weather_location,
        "eval_df": eval_df,
    }


def _fmt(val: Optional[float], suffix: str = "") -> str:
    return "N/A" if val is None else f"{val}{suffix}"


def _fmt_delta(val: Optional[float]) -> str:
    return "N/A" if val is None else f"{val:+.2f}%"


def build_seasonal_summary_markdown(results: Dict[str, Any]) -> str:
    lines = [
        "# CarbonWise AI: Seasonal Persistence Baseline Evaluation (24h Horizon)",
        "",
        "- **Status:** Experimental evaluation only (**NO production files or artifacts modified**)",
        "- **Dataset:** `datasets/carbon_intensity_hourly.csv` (**unmodified**)",
        f"- **Grid Scope Disclosure:** `{results['grid_scope']}` (All-India National Grid real-time SCADA generation mix, **not Tamil Nadu-only**)",
        f"- **Weather Location Disclosure:** {results['weather_location']} (point ERA5 reanalysis paired with national grid mix; no future weather used)",
        "",
        "## 1. Exact Baseline Definitions",
        "",
        "For every 24-hour forecast origin `t` with target timestamp `T = t + 24h`:",
        "",
        "| Baseline | Formula | Lookup Timestamp | Note |",
        "| --- | --- | --- | --- |",
        "| **Current persistence** | `I(t)` | `t` | Last observed value at forecast origin |",
        "| **Previous-day same-hour persistence** | `I(T - 24h)` | `t + 24h - 24h = t` | Algebraically identical to `I(t)` for a 24h horizon |",
        "| **Previous-week same-hour persistence** | `I(T - 168h)` | `t + 24h - 168h = t - 144h` | Same weekday & hour one week earlier (`6` days prior to origin `t`) |",
        "| **Direct RF 24h** | `RF_24h(X_t)` | `X` at origin `t` | Unmodified saved `saved_models/random_forest_carbon_24h.pkl` output |",
        "| **50/50 Blends** | `0.5 * Direct + 0.5 * Baseline` | Strictly `<= t` | Fixed equal weights; zero test-set tuning |",
        "",
        "## 2. Test Origin Window & Missing-History Exclusions",
        "",
        f"- **Exact direct 24h test origin window:** `{results['origin_start']}` → `{results['origin_end']}` (`{results['total_origins']}` origins)",
        f"- **Corresponding target window:** `{results['target_start']}` → `{results['target_end']}`",
        f"- **Strict common-origin intersection (all baselines available):** **`{results['common_count']}`** origins (`{results['common_excluded']}` excluded due to missing exact `t - 144h` historical timestamps; zero substitution/imputation)",
        f"- **Missing `t - 144h` calendar dates encountered:** `{results['missing_prev_week_dates'] or 'None'}`",
        "",
        "### Availability per Baseline (Unrestricted Available Origins)",
        "",
        "| Method | Valid Samples | Excluded (Missing History) | MAE | RMSE | R² | MAPE (%) |",
        "| --- | :---: | :---: | :---: | :---: | :---: | :---: |",
    ]
    for r in results["availability_results"]:
        lines.append(
            f"| **{r['model']}** | {r['n_samples']} | {r['excluded_missing_history']} | "
            f"{_fmt(r['MAE'])} | {_fmt(r['RMSE'])} | {_fmt(r['R2'])} | {_fmt(r['MAPE'], '%')} |"
        )

    lines.extend([
        "",
        f"## 3. Strict Identical-Origin Comparison (`n = {results['common_count']}` Common Origins)",
        "",
        "| Method | MAE | RMSE | R² | MAPE (%) | Δ MAE vs. Current `I(t)` | Δ MAE vs. Direct RF |",
        "| --- | :---: | :---: | :---: | :---: | :---: | :---: |",
    ])
    for r in results["common_results"]:
        lines.append(
            f"| **{r['model']}** | {_fmt(r['MAE'])} | {_fmt(r['RMSE'])} | {_fmt(r['R2'])} | "
            f"{_fmt(r['MAPE'], '%')} | {_fmt_delta(r['mae_delta_vs_current_persist_pct'])} | "
            f"{_fmt_delta(r['mae_delta_vs_direct_pct'])} |"
        )

    best = results["best_common"]
    beats_curr = best["MAE"] < results["current_persist_common_mae"]
    lines.extend([
        "",
        "*Units: MAE and RMSE in `gCO2eq/kWh`. Positive `Δ MAE` means lower error (improvement).*",
        "",
        "## 4. Conclusion",
        "",
        f"- **Best method on common `{results['common_count']}` origins:** `{best['model']}` (MAE `{best['MAE']}`, RMSE `{best['RMSE']}`, R² `{best['R2']}`, MAPE `{best['MAPE']}%`).",
        f"- **Beats current persistence `I(t)` (MAE `{results['current_persist_common_mae']}`)?** {'Yes' if beats_curr else 'No'}",
        "- **Production status:** No model was promoted; `predictor.py`, `api/app.py`, and all existing `saved_models/*.pkl` artifacts remain untouched.",
        "",
    ])
    return "\n".join(lines)


def save_seasonal_outputs(
    results: Dict[str, Any],
    output_csv: Optional[str] = None,
    output_summary: Optional[str] = None,
) -> Tuple[str, str]:
    eval_dir = os.path.dirname(os.path.abspath(__file__))
    csv_path = output_csv or os.path.join(eval_dir, "seasonal_baseline_24h_predictions.csv")
    md_path = output_summary or os.path.join(eval_dir, "seasonal_baseline_24h_summary.md")

    os.makedirs(os.path.dirname(csv_path), exist_ok=True)
    os.makedirs(os.path.dirname(md_path), exist_ok=True)

    results["eval_df"].to_csv(csv_path, index=False)
    with open(md_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(build_seasonal_summary_markdown(results))
    return csv_path, md_path


if __name__ == "__main__":
    res = run_seasonal_baseline_evaluation()
    csv_out, md_out = save_seasonal_outputs(res)
    print(build_seasonal_summary_markdown(res))
    print(f"Saved CSV:     {csv_out} ({len(res['eval_df'])} rows)")
    print(f"Saved summary: {md_out}")
