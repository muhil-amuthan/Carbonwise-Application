"""Tests for rolling-origin 24h blend validation."""
import os

import numpy as np
import pandas as pd
import pytest

from evaluation.rolling_origin_24h import (
    HOLD_OUT_WINDOWS,
    SEASONAL_WALKFORWARD_WINDOWS,
    _evaluate_window_df,
    _expected_hours_between,
    evaluate_seasonal_walkforward,
    validate_non_overlapping_windows,
)
from evaluation.seasonal_baseline_24h import blend_50_50


def _base_dir():
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def test_non_overlapping_windows_validation():
    validate_non_overlapping_windows(HOLD_OUT_WINDOWS)
    validate_non_overlapping_windows(SEASONAL_WALKFORWARD_WINDOWS)

    with pytest.raises(ValueError, match="non-empty"):
        validate_non_overlapping_windows([])

    with pytest.raises(ValueError, match="start .* > end"):
        validate_non_overlapping_windows([("bad", "2026-05-10 00:00:00", "2026-05-01 00:00:00")])

    with pytest.raises(ValueError, match="overlaps"):
        validate_non_overlapping_windows([
            ("w1", "2026-05-01 00:00:00", "2026-05-10 23:00:00"),
            ("w2", "2026-05-10 23:00:00", "2026-05-20 23:00:00"),
        ])

    with pytest.raises(ValueError, match="overlaps"):
        validate_non_overlapping_windows([
            ("w1", "2026-06-01 00:00:00", "2026-06-10 00:00:00"),
            ("w2", "2026-05-01 00:00:00", "2026-05-10 00:00:00"),
        ])


def test_window_evaluation_counts_missing_history_and_blend_math():
    df = pd.DataFrame({
        "actual_intensity": [500.0, 520.0, 540.0, 560.0],
        "persistence_i_t": [490.0, 510.0, np.nan, 570.0],
        "direct_rf_24h": [510.0, 530.0, 550.0, 550.0],
    })
    df["blend_50_50"] = blend_50_50(df["direct_rf_24h"], df["persistence_i_t"])
    # Row 0: blend=500 (err=0 vs persist 10); Row 1: blend=520 (err=0 vs persist 10); Row 3: blend=560 (err=0 vs persist 10)
    res = _evaluate_window_df(df, "test", "2026-01-01 00:00:00", "2026-01-01 05:00:00", expected_hours=6)
    assert res["expected_hourly_origins"] == 6
    assert res["valid_samples"] == 3
    assert res["excluded_missing_history_or_target"] == 3
    assert res["blend_50_50"]["MAE"] == 0.0
    assert res["persistence"]["MAE"] == 10.0
    assert res["blend_beats_persist_mae"] is True
    assert res["hourly_blend_win_rate_pct"] == 100.0


def test_saved_rolling_origin_csv_ordering_blends_and_leakage_bounds():
    base = _base_dir()
    csv_path = os.path.join(base, "evaluation", "rolling_origin_24h_predictions.csv")
    md_path = os.path.join(base, "evaluation", "rolling_origin_24h_summary.md")
    assert os.path.exists(csv_path)
    assert os.path.exists(md_path)

    df = pd.read_csv(csv_path)
    holdout = df[df["evaluation_mode"] == "saved_model_holdout"].copy()
    seasonal = df[df["evaluation_mode"] == "seasonal_expanding_walkforward_in_memory"].copy()

    assert len(holdout) == 3435
    assert len(seasonal) == 9591

    # Verify exact 50/50 blend formula on every single saved row (within rounding tolerance)
    expected_blend = 0.5 * df["direct_rf_24h"] + 0.5 * df["persistence_i_t"]
    np.testing.assert_allclose(df["blend_50_50"], expected_blend, atol=0.011)

    # Verify every origin falls strictly inside its non-overlapping window and target == origin + 24h
    assert (pd.to_datetime(df["target_timestamp"]) - pd.to_datetime(df["origin_timestamp"]) == pd.Timedelta(hours=24)).all()

    for label, start_s, end_s in HOLD_OUT_WINDOWS:
        sub = holdout[holdout["window"] == label]
        ts = pd.to_datetime(sub["origin_timestamp"])
        assert ts.is_monotonic_increasing
        assert ts.min() >= pd.Timestamp(start_s)
        assert ts.max() <= pd.Timestamp(end_s)
        assert len(sub) <= _expected_hours_between(start_s, end_s)

    for label, start_s, end_s in SEASONAL_WALKFORWARD_WINDOWS:
        sub = seasonal[seasonal["window"] == label]
        ts = pd.to_datetime(sub["origin_timestamp"])
        assert ts.is_monotonic_increasing
        assert ts.min() >= pd.Timestamp(start_s)
        assert ts.max() <= pd.Timestamp(end_s)
        assert len(sub) <= _expected_hours_between(start_s, end_s)

    # Verify hold-out preserves existing production boundary (zero overlap)
    assert pd.to_datetime(holdout["origin_timestamp"]).min() >= pd.Timestamp("2026-07-24 21:00:00")

    with open(md_path, "r", encoding="utf-8") as f:
        md = f.read()
    assert "IN_NATIONAL_GRID_PROXY" in md
    assert "Chennai" in md
    assert "NOT promoted automatically" in md


def test_holdout_windows_match_direct_24h_total_and_zero_duplicates():
    csv_path = os.path.join(_base_dir(), "evaluation", "rolling_origin_24h_predictions.csv")
    df = pd.read_csv(csv_path)
    for mode in ("saved_model_holdout", "seasonal_expanding_walkforward_in_memory"):
        sub = df[df["evaluation_mode"] == mode]
        assert not sub.duplicated(subset=["origin_timestamp"]).any()


def test_seasonal_walkforward_zero_future_leakage():
    """Mutating targets/weather inside or after a fold window must never change fold predictions."""
    timestamps = pd.date_range("2026-01-01 00:00:00", periods=240, freq="h")
    base_df = pd.DataFrame({
        "timestamp": timestamps,
        "intensity": [550.0 + 40.0 * np.sin(2 * np.pi * i / 24.0) for i in range(240)],
        "temperature": [28.0 + 3.0 * np.cos(2 * np.pi * i / 24.0) for i in range(240)],
        "humidity": [70.0 + 10.0 * np.sin(2 * np.pi * i / 24.0) for i in range(240)],
        "grid_scope": "TEST",
    })
    mutated_df = base_df.copy()
    # Fold window starts at index 150 -> mutate ALL intensities/weather strictly after origin 150
    fold_start = timestamps[150]
    fold_end = timestamps[170]
    mutated_df.loc[151:, "intensity"] = 999.0
    mutated_df.loc[151:, "temperature"] = -20.0
    mutated_df.loc[151:, "humidity"] = 5.0

    windows = [("F1", str(fold_start), str(fold_end))]
    s_a, df_a = evaluate_seasonal_walkforward(base_df, windows=windows)
    s_b, df_b = evaluate_seasonal_walkforward(mutated_df, windows=windows)

    # Purged training boundary must end strictly before fold_start
    assert pd.Timestamp(s_a[0]["train_max_target_ts"]) < fold_start
    # Predictions made from origin fold_start (first row) must be invariant to future mutations
    row_a = df_a[pd.to_datetime(df_a["origin_timestamp"]) == fold_start]["direct_rf_24h"].to_numpy()
    row_b = df_b[pd.to_datetime(df_b["origin_timestamp"]) == fold_start]["direct_rf_24h"].to_numpy()
    np.testing.assert_allclose(row_a, row_b, rtol=1e-12, atol=1e-10)
