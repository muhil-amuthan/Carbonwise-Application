"""Tests for direct multi-horizon models, purged splits, and predictor promotion."""
import os

import joblib
import numpy as np
import pandas as pd
import pytest

from api.app import app
from evaluation.backtest import _derive_training_boundary, _prepare_hourly_grid
from prediction.predictor import EXPECTED_FEATURES, PROMOTED_DIRECT_HORIZONS, CarbonPredictor
from training.train_direct import (
    MODEL_FILENAMES,
    build_direct_horizon_frame,
    split_direct_horizon_purged,
)


def _sample_context():
    return {
        "timestamp": "2026-12-18T22:00:00",
        "temperature": 26.5,
        "humidity": 82.0,
        "intensity_history": [580.0 + (i % 12) * 3.5 for i in range(25)],
    }


def test_all_direct_artifacts_exist_with_valid_schema():
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    model_dir = os.path.join(base_dir, "saved_models")

    # Original recursive production artifact still intact
    base_path = os.path.join(model_dir, "random_forest_carbon.pkl")
    assert os.path.exists(base_path)
    base_art = joblib.load(base_path)
    assert base_art["features"] == EXPECTED_FEATURES
    assert "horizon_hours" not in base_art  # original file unmodified

    for h, fname in MODEL_FILENAMES.items():
        path = os.path.join(model_dir, fname)
        assert os.path.exists(path), f"Missing direct artifact: {path}"
        art = joblib.load(path)
        assert art["features"] == EXPECTED_FEATURES
        assert art["horizon_hours"] == h
        assert art["model_strategy"] == "direct"
        assert art["model"].n_features_in_ == len(EXPECTED_FEATURES)
        assert art["grid_scope"] == "IN_NATIONAL_GRID_PROXY"


def test_horizon_alignment_and_purged_split_prevent_leakage():
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    dataset_path = os.path.join(base_dir, "datasets", "carbon_intensity_hourly.csv")
    hourly = _prepare_hourly_grid(dataset_path)
    boundary = _derive_training_boundary(hourly, EXPECTED_FEATURES, train_ratio=0.8)
    cutoff = pd.Timestamp(boundary["train_max_target_ts"])
    test_start = pd.Timestamp(boundary["test_start"])

    # Verify horizon target equals exact intensity at timestamp + h hours
    lookup = hourly.set_index("timestamp")["intensity"]
    for h in (1, 6, 12, 24):
        hdf = build_direct_horizon_frame(hourly, horizon_hours=h)
        sample = hdf.iloc[::2000]
        for _, row in sample.iterrows():
            expected_ts = pd.Timestamp(row["timestamp"]) + pd.Timedelta(hours=h)
            assert pd.Timestamp(row["target_timestamp"]) == expected_ts
            assert row["target_horizon"] == lookup.loc[expected_ts]

        train_h, test_h = split_direct_horizon_purged(hdf, cutoff, test_start)
        assert pd.to_datetime(train_h["target_timestamp"]).max() <= cutoff
        assert pd.to_datetime(test_h["timestamp"]).min() >= test_start
        assert pd.to_datetime(test_h["target_timestamp"]).min() > pd.to_datetime(train_h["target_timestamp"]).max()
        # Verify purged origin gap matches h - 1 hours
        assert pd.to_datetime(train_h["timestamp"]).max() <= cutoff - pd.Timedelta(hours=h)


def test_predictor_routes_promoted_horizons_and_keeps_recursive_pure():
    predictor = CarbonPredictor()
    assert sorted(predictor.direct_models.keys()) == list(PROMOTED_DIRECT_HORIZONS)

    ctx = _sample_context()
    hybrid = predictor.predict(24, context=ctx, use_direct=True)
    pure_rec = predictor.predict(24, context=ctx, use_direct=False)

    assert hybrid["directHorizonsUsed"] == [6, 12, 24]
    assert pure_rec["directHorizonsUsed"] == []

    X_origin = predictor._build_feature_row(
        pd.Timestamp(ctx["timestamp"]).to_pydatetime(),
        ctx["temperature"],
        ctx["humidity"],
        ctx["intensity_history"],
    )

    for dp_h, dp_r in zip(hybrid["data_points"], pure_rec["data_points"]):
        step = dp_h["horizonHours"]
        if step == 24:
            assert dp_h["forecastStrategy"] == "direct_persistence_blend"
            assert dp_h["isRecursive"] is False
            assert dp_h["weatherSource"] == "observed_at_origin"
            assert dp_h["modelArtifact"] == "random_forest_carbon_24h.pkl"
            direct_24 = float(predictor.direct_models[24].predict(X_origin)[0])
            curr_int = float(ctx["intensity_history"][-1])
            expected_blend = round(0.5 * direct_24 + 0.5 * curr_int, 2)
            assert dp_h["predictedIntensity"] == expected_blend
            assert dp_h["blendedPrediction"] == expected_blend
        elif step in PROMOTED_DIRECT_HORIZONS:
            assert dp_h["forecastStrategy"] == "direct"
            assert dp_h["isRecursive"] is False
            assert dp_h["weatherSource"] == "observed_at_origin"
            assert dp_h["modelArtifact"] == f"random_forest_carbon_{step}h.pkl"
            expected = round(float(predictor.direct_models[step].predict(X_origin)[0]), 2)
            assert dp_h["predictedIntensity"] == expected
        else:
            assert dp_h["forecastStrategy"] == "recursive"
            assert dp_h["modelArtifact"] == "random_forest_carbon.pkl"
            # Direct/blended outputs must never contaminate intermediate recursive steps
            assert dp_h["predictedIntensity"] == dp_r["predictedIntensity"]


def test_predictor_falls_back_gracefully_when_direct_model_missing_or_invalid(tmp_path):
    base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    rec_path = os.path.join(base_dir, "saved_models", "random_forest_carbon.pkl")

    # Save a corrupt 6h direct model with mismatched horizon metadata
    bad_6h = tmp_path / "random_forest_carbon_6h.pkl"
    real_art = joblib.load(os.path.join(base_dir, "saved_models", "random_forest_carbon_6h.pkl"))
    real_art["horizon_hours"] = 12  # wrong metadata!
    joblib.dump(real_art, bad_6h)

    predictor = CarbonPredictor(
        model_path=rec_path,
        direct_model_dir=str(tmp_path),
        direct_horizons=(6, 12, 24),
    )
    assert predictor.is_ready is True
    assert predictor.direct_models == {}
    assert 6 in predictor.direct_load_errors and "metadata mismatch" in predictor.direct_load_errors[6]
    assert 12 in predictor.direct_load_errors

    res = predictor.predict(6, context=_sample_context())
    assert res["directHorizonsUsed"] == []
    assert res["data_points"][5]["forecastStrategy"] == "recursive"


def test_api_exposes_direct_horizons_metadata():
    client = app.test_client()
    h = client.get("/health")
    assert h.status_code == 200
    assert h.get_json()["directHorizonsLoaded"] == [6, 12, 24]

    p24 = client.get("/api/prediction/24h")
    assert p24.status_code == 200
    body = p24.get_json()
    assert body["directHorizonsUsed"] == [6, 12, 24]
    assert body["dataPoints"][5]["forecastStrategy"] == "direct"
    assert body["dataPoints"][11]["forecastStrategy"] == "direct"
    assert body["dataPoints"][23]["forecastStrategy"] == "direct_persistence_blend"
    assert body["dataPoints"][0]["forecastStrategy"] == "recursive"
    assert body["dataPoints"][1]["forecastStrategy"] == "recursive"
