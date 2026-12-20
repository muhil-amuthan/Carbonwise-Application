"""Tests for experimental residual 24h model, reconstruction, leakage prevention, and metrics."""
import os

import joblib
import numpy as np
import pandas as pd
import pytest

from evaluation.backtest import _derive_training_boundary, _prepare_hourly_grid, compute_metrics
from prediction.predictor import EXPECTED_FEATURES
from training.train_direct import split_direct_horizon_purged
from training.train_residual_24h_exp import (
    EXPERIMENTAL_MODEL_FILENAME,
    HORIZON_HOURS,
    blend_predictions,
    build_residual_24h_frame,
    load_residual_artifact,
    reconstruct_from_delta,
)


def _base_dir():
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def test_reconstruct_from_delta_math_and_validation():
    cur = [600.0, 550.5, 700.0]
    delta = [12.5, -20.5, 0.0]
    out = reconstruct_from_delta(cur, delta)
    np.testing.assert_allclose(out, [612.5, 530.0, 700.0])

    with pytest.raises(ValueError, match="Shape mismatch"):
        reconstruct_from_delta([600.0], [1.0, 2.0])
    with pytest.raises(ValueError, match="Non-finite"):
        reconstruct_from_delta([600.0], [float("nan")])


def test_blend_predictions_math_and_validation():
    r = [100.0, 200.0]
    d = [130.0, 230.0]
    p = [160.0, 260.0]
    np.testing.assert_allclose(blend_predictions(r, d, p, (1/3, 1/3, 1/3)), [130.0, 230.0])
    np.testing.assert_allclose(blend_predictions(r, d, p, (0.5, 0.0, 0.5)), [130.0, 230.0])

    with pytest.raises(ValueError, match="sum to 1.0"):
        blend_predictions(r, d, p, (0.5, 0.5, 0.5))
    with pytest.raises(ValueError, match="non-negative"):
        blend_predictions(r, d, p, (-0.1, 0.6, 0.5))
    with pytest.raises(ValueError, match="identical shape"):
        blend_predictions([100.0], d, p, (0.5, 0.25, 0.25))


def test_experimental_artifact_loads_and_rejects_invalid(tmp_path):
    exp_path = os.path.join(_base_dir(), "saved_models", "experimental", EXPERIMENTAL_MODEL_FILENAME)
    art = load_residual_artifact(exp_path)
    assert art["features"] == EXPECTED_FEATURES
    assert art["horizon_hours"] == 24
    assert art["model_strategy"] == "direct_residual"
    assert art["target_definition"] == "intensity(t+24) - intensity(t)"
    assert art["experimental"] is True
    assert art["promoted_to_production"] is False
    assert art["model"].n_features_in_ == len(EXPECTED_FEATURES)
    assert art["grid_scope"] == "IN_NATIONAL_GRID_PROXY"

    with pytest.raises(FileNotFoundError):
        load_residual_artifact(str(tmp_path / "missing.pkl"))

    bad = dict(art)
    bad["model_strategy"] = "direct"
    bad_path = tmp_path / "bad_strategy.pkl"
    joblib.dump(bad, bad_path)
    with pytest.raises(ValueError, match="direct_residual"):
        load_residual_artifact(str(bad_path))

    bad_h = dict(art)
    bad_h["horizon_hours"] = 12
    bad_h_path = tmp_path / "bad_horizon.pkl"
    joblib.dump(bad_h, bad_h_path)
    with pytest.raises(ValueError, match="horizon_hours=24"):
        load_residual_artifact(str(bad_h_path))


def test_residual_frame_split_and_future_mutation_leakage():
    base = _base_dir()
    dataset_path = os.path.join(base, "datasets", "carbon_intensity_hourly.csv")
    exp_path = os.path.join(base, "saved_models", "experimental", EXPERIMENTAL_MODEL_FILENAME)
    art = load_residual_artifact(exp_path)
    model = art["model"]

    hourly = _prepare_hourly_grid(dataset_path)
    boundary = _derive_training_boundary(hourly, EXPECTED_FEATURES, train_ratio=0.8)
    cutoff = pd.Timestamp(boundary["train_max_target_ts"])
    test_start = pd.Timestamp(boundary["test_start"])

    frame = build_residual_24h_frame(hourly)
    np.testing.assert_allclose(
        frame["actual_delta_24h"].to_numpy(),
        (frame["target_horizon"] - frame["intensity"]).to_numpy(),
        atol=1e-9,
    )

    train_24, test_24 = split_direct_horizon_purged(frame, cutoff, test_start)
    assert len(train_24) == 13455
    assert pd.to_datetime(train_24["target_timestamp"]).max() <= cutoff
    assert pd.to_datetime(test_24["timestamp"]).min() >= test_start
    assert pd.to_datetime(test_24["target_timestamp"]).min() > pd.to_datetime(train_24["target_timestamp"]).max()

    # Corrupt everything strictly after origin t -> feature row & residual prediction from t must not change
    hourly_a = hourly.tail(120).reset_index(drop=True)
    hourly_b = hourly_a.copy()
    origin_pos = 40
    origin_ts = pd.Timestamp(hourly_a.loc[origin_pos, "timestamp"])
    hourly_b.loc[origin_pos + 1 :, "intensity"] = 999.0
    hourly_b.loc[origin_pos + 1 :, "temperature"] = -40.0
    hourly_b.loc[origin_pos + 1 :, "humidity"] = 1.0

    fa = build_residual_24h_frame(hourly_a)
    fb = build_residual_24h_frame(hourly_b)
    row_a = fa[pd.to_datetime(fa["timestamp"]) == origin_ts][EXPECTED_FEATURES]
    row_b = fb[pd.to_datetime(fb["timestamp"]) == origin_ts][EXPECTED_FEATURES]
    np.testing.assert_array_equal(row_a.to_numpy(), row_b.to_numpy())

    pred_a = reconstruct_from_delta(row_a["intensity"], model.predict(row_a))
    pred_b = reconstruct_from_delta(row_b["intensity"], model.predict(row_b))
    np.testing.assert_allclose(pred_a, pred_b, rtol=1e-12, atol=1e-10)


def test_saved_residual_csv_metrics_and_report_integrity():
    base = _base_dir()
    csv_path = os.path.join(base, "evaluation", "residual_24h_predictions.csv")
    md_path = os.path.join(base, "evaluation", "residual_24h_summary.md")
    assert os.path.exists(csv_path)
    assert os.path.exists(md_path)

    df = pd.read_csv(csv_path)
    assert len(df) == 3435
    # Verify saved reconstruction formula matches to rounding tolerance
    recon_check = df["current_intensity"] + df["predicted_delta_24h"]
    np.testing.assert_allclose(df["residual_prediction"], recon_check, atol=0.02)

    m_res = compute_metrics(df["actual_intensity"], df["residual_prediction"])
    m_dir = compute_metrics(df["actual_intensity"], df["direct_prediction"])
    m_rec = compute_metrics(df["actual_intensity"], df["recursive_prediction"])
    m_per = compute_metrics(df["actual_intensity"], df["persistence_prediction"])

    assert m_res["MAE"] == 9.77
    assert m_dir["MAE"] == 9.84
    assert m_rec["MAE"] == 18.26
    assert m_per["MAE"] == 9.38

    with open(md_path, "r", encoding="utf-8") as f:
        md = f.read()
    assert "NOT promoted to production" in md
    assert "IN_NATIONAL_GRID_PROXY" in md
    assert "Chennai" in md
