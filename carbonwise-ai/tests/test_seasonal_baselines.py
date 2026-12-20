"""Tests for seasonal persistence 24h baseline evaluation."""
import os

import numpy as np
import pandas as pd
import pytest

from evaluation.seasonal_baseline_24h import (
    blend_50_50,
    lookup_historical_intensity,
    run_seasonal_baseline_evaluation,
)


def test_exact_24h_and_168h_historical_lookups():
    timestamps = pd.date_range("2026-10-01 00:00:00", periods=200, freq="h")
    hourly = pd.DataFrame({
        "timestamp": timestamps,
        "intensity": [float(400 + i) for i in range(200)],
    })
    # Origin index 160 -> target index 184 (origin + 24h)
    origin_ts = timestamps[160]
    target_ts = timestamps[184]
    assert target_ts - origin_ts == pd.Timedelta(hours=24)

    curr, curr_ts = lookup_historical_intensity(hourly, [origin_ts], lookback_hours=0)
    prev_day, prev_day_ts = lookup_historical_intensity(hourly, [target_ts], lookback_hours=24)
    prev_week, prev_week_ts = lookup_historical_intensity(hourly, [target_ts], lookback_hours=168)

    assert pd.Timestamp(curr_ts[0]) == origin_ts
    assert pd.Timestamp(prev_day_ts[0]) == origin_ts
    assert pd.Timestamp(prev_week_ts[0]) == origin_ts - pd.Timedelta(hours=144)
    assert pd.Timestamp(prev_week_ts[0]) == timestamps[16]
    assert curr[0] == 560.0
    assert prev_day[0] == 560.0
    assert prev_week[0] == 416.0


def test_missing_historical_timestamp_returns_nan_without_substitution():
    timestamps = pd.date_range("2026-10-01 00:00:00", periods=200, freq="h")
    hourly = pd.DataFrame({
        "timestamp": timestamps,
        "intensity": [float(500 + i) for i in range(200)],
    })
    # Drop exact index 16 (t - 144h for origin 160 / target 184), leaving neighbors 15 and 17 intact
    hourly_gap = hourly.drop(index=16).reset_index(drop=True)
    target_ts = timestamps[184]

    vals, lookup_ts = lookup_historical_intensity(hourly_gap, [target_ts], lookback_hours=168)
    assert pd.Timestamp(lookup_ts[0]) == timestamps[16]
    assert np.isnan(vals[0])  # Must NOT borrow index 15 or 17

    # Duplicate timestamps must raise
    dup = pd.concat([hourly, hourly.iloc[[0]]], ignore_index=True)
    with pytest.raises(ValueError, match="duplicate timestamps"):
        lookup_historical_intensity(dup, [target_ts], lookback_hours=24)


def test_no_future_data_leakage_in_seasonal_lookups():
    timestamps = pd.date_range("2026-10-01 00:00:00", periods=200, freq="h")
    hourly_a = pd.DataFrame({
        "timestamp": timestamps,
        "intensity": [float(500 + i) for i in range(200)],
    })
    hourly_b = hourly_a.copy()
    origin_pos = 160
    origin_ts = timestamps[origin_pos]
    target_ts = timestamps[origin_pos + 24]

    # Mutate all future observations strictly after origin_pos
    hourly_b.loc[origin_pos + 1 :, "intensity"] = 9999.0

    for lb_ts, lb_h in ((origin_ts, 0), (target_ts, 24), (target_ts, 168)):
        va, _ = lookup_historical_intensity(hourly_a, [lb_ts], lookback_hours=lb_h)
        vb, _ = lookup_historical_intensity(hourly_b, [lb_ts], lookback_hours=lb_h)
        np.testing.assert_array_equal(va, vb)


def test_blend_50_50_math_and_nan_propagation():
    out = blend_50_50([500.0, 600.0, 700.0], [520.0, np.nan, 680.0])
    assert out[0] == 510.0
    assert np.isnan(out[1])
    assert out[2] == 690.0

    with pytest.raises(ValueError, match="Shape mismatch"):
        blend_50_50([500.0], [500.0, 510.0])


def test_saved_seasonal_evaluation_common_origins_and_integrity():
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    csv_path = os.path.join(base_dir, "evaluation", "seasonal_baseline_24h_predictions.csv")
    md_path = os.path.join(base_dir, "evaluation", "seasonal_baseline_24h_summary.md")
    assert os.path.exists(csv_path)
    assert os.path.exists(md_path)

    res = run_seasonal_baseline_evaluation()
    assert res["total_origins"] == 3435
    assert res["common_count"] == 3411
    assert res["common_excluded"] == 24
    assert res["missing_prev_week_dates"] == ["2026-11-23"]

    df = res["eval_df"]
    np.testing.assert_array_equal(
        df["persistence_current_t"].to_numpy(),
        df["persistence_prev_day_t"].to_numpy(),
    )

    # Every row in the common comparison table must share the exact same n_samples
    assert all(r["n_samples"] == 3411 for r in res["common_results"])

    with open(md_path, "r", encoding="utf-8") as f:
        md = f.read()
    assert "IN_NATIONAL_GRID_PROXY" in md
    assert "Chennai" in md
    assert "No model was promoted" in md
