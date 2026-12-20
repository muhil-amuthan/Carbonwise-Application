"""Tests for production fixed 50/50 24-hour direct + persistence blend."""
import os
import shutil

import joblib
import numpy as np
import pandas as pd
import pytest

from api.app import app
from prediction.predictor import (
    BLEND_24H_DIRECT_WEIGHT,
    BLEND_24H_PERSISTENCE_WEIGHT,
    CarbonPredictor,
)


def _sample_context():
    return {
        "timestamp": "2026-12-18T22:00:00",
        "temperature": 26.5,
        "humidity": 82.0,
        "intensity_history": [580.0 + (i % 12) * 3.5 for i in range(25)],
    }


def _base_dir():
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def test_blend_50_50_calculation_and_invalid_persistence_inputs():
    assert BLEND_24H_DIRECT_WEIGHT == 0.5
    assert BLEND_24H_PERSISTENCE_WEIGHT == 0.5
    assert CarbonPredictor._blend_24h_prediction(706.11, 713.53) == pytest.approx(709.82)
    assert CarbonPredictor._blend_24h_prediction(500.0, 600.0) == pytest.approx(550.0)

    for bad in (None, float("nan"), float("inf"), -float("inf"), True, "invalid"):
        with pytest.raises(ValueError, match="current_intensity"):
            CarbonPredictor._blend_24h_prediction(500.0, bad)
        with pytest.raises(ValueError, match="direct_24h_prediction"):
            CarbonPredictor._blend_24h_prediction(bad, 500.0)


def test_24h_horizon_uses_blend_and_metadata_while_1h_6h_12h_unchanged():
    predictor = CarbonPredictor()
    ctx = _sample_context()
    res = predictor.predict(24, context=ctx)
    points = res["data_points"]
    X_origin = predictor._build_feature_row(
        pd.Timestamp(ctx["timestamp"]).to_pydatetime(),
        ctx["temperature"],
        ctx["humidity"],
        ctx["intensity_history"],
    )

    # 1h, 6h, 12h must NOT be blended
    p1 = points[0]
    p6 = points[5]
    p12 = points[11]
    assert p1["forecastStrategy"] == "recursive"
    assert "blendWeights" not in p1
    assert p6["forecastStrategy"] == "direct"
    assert "blendWeights" not in p6
    assert p6["predictedIntensity"] == round(float(predictor.direct_models[6].predict(X_origin)[0]), 2)
    assert p12["forecastStrategy"] == "direct"
    assert "blendWeights" not in p12
    assert p12["predictedIntensity"] == round(float(predictor.direct_models[12].predict(X_origin)[0]), 2)

    # 24h must apply exact 50/50 blend with transparent metadata
    p24 = points[23]
    raw_dir_24 = float(predictor.direct_models[24].predict(X_origin)[0])
    raw_curr = float(ctx["intensity_history"][-1])
    expected_blend = round(0.5 * raw_dir_24 + 0.5 * raw_curr, 2)

    assert p24["forecastStrategy"] == "direct_persistence_blend"
    assert p24["isRecursive"] is False
    assert p24["weatherSource"] == "observed_at_origin"
    assert p24["modelArtifact"] == "random_forest_carbon_24h.pkl"
    assert p24["blendWeights"] == {"direct": 0.5, "persistence": 0.5}
    assert p24["directModelPrediction"] == round(raw_dir_24, 2)
    assert p24["persistencePrediction"] == round(raw_curr, 2)
    assert p24["blendedPrediction"] == expected_blend
    assert p24["predictedIntensity"] == expected_blend

    # Verify standalone 1h, 6h, 12h calls match exact corresponding points
    assert predictor.predict(1, context=ctx)["data_points"][0]["predictedIntensity"] == p1["predictedIntensity"]
    assert predictor.predict(6, context=ctx)["data_points"][5]["predictedIntensity"] == p6["predictedIntensity"]
    assert predictor.predict(12, context=ctx)["data_points"][11]["predictedIntensity"] == p12["predictedIntensity"]


def test_missing_or_nan_current_intensity_rejected_safely():
    predictor = CarbonPredictor()
    for bad_val in (float("nan"), float("inf"), None, "bad", True):
        ctx = _sample_context()
        ctx["intensity_history"][-1] = bad_val
        with pytest.raises(ValueError):
            predictor.predict(24, context=ctx)


def test_24h_direct_model_missing_falls_back_to_recursive_without_blend(tmp_path):
    model_dir = os.path.join(_base_dir(), "saved_models")
    rec_path = os.path.join(model_dir, "random_forest_carbon.pkl")
    # Copy only 6h and 12h direct models — omit 24h!
    for h in (6, 12):
        shutil.copyfile(
            os.path.join(model_dir, f"random_forest_carbon_{h}h.pkl"),
            tmp_path / f"random_forest_carbon_{h}h.pkl",
        )

    predictor = CarbonPredictor(
        model_path=rec_path,
        direct_model_dir=str(tmp_path),
        direct_horizons=(6, 12, 24),
    )
    assert sorted(predictor.direct_models.keys()) == [6, 12]
    assert 24 in predictor.direct_load_errors

    res = predictor.predict(24, context=_sample_context())
    assert res["directHorizonsUsed"] == [6, 12]
    p24 = res["data_points"][23]
    assert p24["forecastStrategy"] == "recursive"
    assert p24["isRecursive"] is True
    assert p24["modelArtifact"] == "random_forest_carbon.pkl"
    assert "blendWeights" not in p24
    assert "blendedPrediction" not in p24


def test_api_24h_blend_compatibility_and_metadata():
    client = app.test_client()
    resp = client.get("/api/prediction/24h")
    assert resp.status_code == 200
    body = resp.get_json()

    for key in (
        "id", "predictedAt", "referenceTimestamp", "dataSource", "isLive",
        "gridScope", "weatherAssumedConstant", "modelType", "features",
        "directHorizonsUsed", "dataPoints", "bestChargingTime",
        "bestApplianceTime", "recommendation", "recommendationStatus",
        "baselineIntensity", "baselineMethod", "estimatedCarbonSavingPercent",
    ):
        assert key in body

    p1, p6, p12, p24 = body["dataPoints"][0], body["dataPoints"][5], body["dataPoints"][11], body["dataPoints"][23]
    assert p1["forecastStrategy"] == "recursive" and p1["predictedIntensity"] == 716.38
    assert p6["forecastStrategy"] == "direct" and p6["predictedIntensity"] == 720.64
    assert p12["forecastStrategy"] == "direct" and p12["predictedIntensity"] == 518.21
    assert p24["forecastStrategy"] == "direct_persistence_blend"
    assert p24["blendWeights"] == {"direct": 0.5, "persistence": 0.5}
    assert p24["directModelPrediction"] == 706.11
    assert p24["persistencePrediction"] == 713.53
    assert p24["blendedPrediction"] == 709.82
    assert p24["predictedIntensity"] == 709.82
