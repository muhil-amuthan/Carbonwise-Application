"""Tests for chronological backtesting, leakage prevention, and metric calculations."""
import os
import math

import numpy as np
import pandas as pd
import pytest

from evaluation.backtest import (
    _collect_valid_origins,
    _forecast_horizons_from_origins,
    _load_artifact,
    _prepare_hourly_grid,
    build_summary_markdown,
    chronological_split,
    compute_metrics,
    run_backtest,
)
from prediction.predictor import CarbonPredictor, MIN_HISTORY_HOURS


def test_chronological_split_preserves_order_and_rejects_bad_inputs():
    df = pd.DataFrame({
        "timestamp": pd.date_range("2026-01-01", periods=10, freq="h"),
        "intensity": [float(500 + i) for i in range(10)],
    })
    train, test = chronological_split(df, train_ratio=0.8)
    assert len(train) == 8
    assert len(test) == 2
    assert train["timestamp"].max() < test["timestamp"].min()
    assert train["timestamp"].is_monotonic_increasing
    assert test["timestamp"].is_monotonic_increasing

    # Unsorted input must be rejected (no silent shuffle/sort hide)
    with pytest.raises(ValueError, match="sorted chronologically"):
        chronological_split(df.sample(frac=1.0, random_state=42), train_ratio=0.8)

    # Duplicate timestamps must be rejected
    dup = pd.concat([df, df.iloc[[0]]], ignore_index=True).sort_values("timestamp")
    with pytest.raises(ValueError, match="duplicate timestamps"):
        chronological_split(dup, train_ratio=0.8)

    # Invalid ratios rejected
    with pytest.raises(ValueError):
        chronological_split(df, train_ratio=1.0)
    with pytest.raises(ValueError):
        chronological_split(df, train_ratio=0.0)


def test_compute_metrics_exact_and_edge_cases():
    actual = [100.0, 200.0, 300.0, 400.0]
    predicted = [110.0, 190.0, 320.0, 380.0]
    m = compute_metrics(actual, predicted)
    assert m["n_samples"] == 4
    assert m["MAE"] == 15.0
    assert m["RMSE"] == pytest.approx(round(math.sqrt((100 + 100 + 400 + 400) / 4), 2))
    ss_res = 100 + 100 + 400 + 400
    ss_tot = float(np.sum((np.array(actual) - 250.0) ** 2))
    assert m["R2"] == round(1.0 - ss_res / ss_tot, 4)
    expected_mape = round(np.mean([10/100, 10/200, 20/300, 20/400]) * 100.0, 2)
    assert m["MAPE"] == expected_mape
    assert m["mape_excluded_zero_actual"] == 0

    # Zero actual values must be excluded from MAPE (never inf/div-by-zero)
    m_zero = compute_metrics([0.0, 100.0, 200.0], [10.0, 110.0, 190.0])
    assert m_zero["mape_excluded_zero_actual"] == 1
    assert m_zero["mape_valid_samples"] == 2
    assert m_zero["MAPE"] == round(np.mean([10/100, 10/200]) * 100.0, 2)

    # All-zero actual -> MAPE is None; constant actual -> R2 is None
    m_all_zero = compute_metrics([0.0, 0.0], [5.0, 5.0])
    assert m_all_zero["MAPE"] is None
    assert m_all_zero["R2"] is None

    # Single sample -> R2 is None
    m_one = compute_metrics([500.0], [510.0])
    assert m_one["MAE"] == 10.0
    assert m_one["R2"] is None

    # Empty / non-finite handling
    m_empty = compute_metrics([], [])
    assert m_empty["n_samples"] == 0
    assert m_empty["MAE"] is None


def test_leakage_prevention_future_mutations_do_not_change_predictions(tmp_path):
    """Mutating future intensity, temperature, and humidity after origin t must NOT alter predictions from t."""
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    model_path = os.path.join(base_dir, "saved_models", "random_forest_carbon.pkl")
    dataset_path = os.path.join(base_dir, "datasets", "carbon_intensity_hourly.csv")

    model, features = _load_artifact(model_path)
    hourly_a = _prepare_hourly_grid(dataset_path).tail(120).reset_index(drop=True)
    hourly_b = hourly_a.copy()

    origin_pos = 40
    origin_ts = pd.Timestamp(hourly_a.loc[origin_pos, "timestamp"])

    # Corrupt everything strictly AFTER origin_ts (t+1 .. end)
    hourly_b.loc[origin_pos + 1 :, "intensity"] = 999.0
    hourly_b.loc[origin_pos + 1 :, "temperature"] = -50.0
    hourly_b.loc[origin_pos + 1 :, "humidity"] = 1.0

    _, hist_a, t_a, h_a, ts_a = _collect_valid_origins(hourly_a, min_origin_ts=origin_ts)
    _, hist_b, t_b, h_b, ts_b = _collect_valid_origins(hourly_b, min_origin_ts=origin_ts)

    # Confirm the origin inputs themselves are bit-for-bit identical (zero leakage)
    np.testing.assert_array_equal(hist_a[:1], hist_b[:1])
    np.testing.assert_array_equal(t_a[:1], t_b[:1])
    np.testing.assert_array_equal(h_a[:1], h_b[:1])

    # Compare the exact prediction trajectory launched from origin_ts
    # (rtol=1e-12 accounts for n_jobs=-1 floating-point summation order in RandomForest)
    preds_a = _forecast_horizons_from_origins(model, features, hist_a[:1], t_a[:1], h_a[:1], ts_a[:1], max_horizon=24)
    preds_b = _forecast_horizons_from_origins(model, features, hist_b[:1], t_b[:1], h_b[:1], ts_b[:1], max_horizon=24)
    np.testing.assert_allclose(preds_a, preds_b, rtol=1e-12, atol=1e-10)


def test_vectorized_backtest_matches_carbon_predictor_exact():
    predictor = CarbonPredictor()
    hourly = _prepare_hourly_grid(predictor.dataset_path)
    tail = hourly.tail(60).reset_index(drop=True)
    origin_pos = MIN_HISTORY_HOURS - 1
    origin_ts = pd.Timestamp(tail.loc[origin_pos, "timestamp"])

    _, hist, temps, hums, ts_list = _collect_valid_origins(tail, min_origin_ts=origin_ts)
    vec_preds = _forecast_horizons_from_origins(
        predictor.model, predictor.features, hist[:1], temps[:1], hums[:1], ts_list[:1], max_horizon=24
    )[0]

    ctx = {
        "timestamp": ts_list[0].isoformat(),
        "temperature": float(temps[0]),
        "humidity": float(hums[0]),
        "intensity_history": [float(v) for v in hist[0]],
    }
    api_preds = [
        dp["predictedIntensity"]
        for dp in predictor.predict(24, context=ctx, use_direct=False)["data_points"]
    ]
    for vp, ap in zip(vec_preds, api_preds):
        assert round(float(vp), 2) == ap


def test_full_backtest_horizons_no_overlap_and_scope_disclosure():
    results = run_backtest(horizons=(1, 6, 12, 24))
    b = results["boundary"]
    assert b["train_max_target_ts"] < b["test_start"] + pd.Timedelta(hours=1)
    assert results["grid_scope"] == "IN_NATIONAL_GRID_PROXY"
    assert "Chennai" in results["weather_location"]

    for h in (1, 6, 12, 24):
        hr = results["horizon_results"][h]
        assert hr["random_forest"]["n_samples"] > 3000
        assert hr["persistence_baseline"]["n_samples"] == hr["random_forest"]["n_samples"]
        assert hr["random_forest"]["MAE"] > 0
        assert hr["random_forest"]["RMSE"] >= hr["random_forest"]["MAE"]
        assert hr["random_forest"]["MAPE"] is not None

    md = build_summary_markdown(results)
    assert "Test (20%)" in md
    assert "IN_NATIONAL_GRID_PROXY" in md
    assert "Chennai" in md
    assert "not Tamil Nadu-only" in md
