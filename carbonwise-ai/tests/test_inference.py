"""Tests for CarbonWise AI Random Forest inference and Flask API."""
from datetime import datetime, timedelta

import joblib
import numpy as np
import pandas as pd
import pytest

from api.app import app
from prediction.predictor import (
    EXPECTED_FEATURES,
    MIN_HISTORY_HOURS,
    CarbonPredictor,
    ModelUnavailableError,
)


def _sample_context(hours_back=MIN_HISTORY_HOURS):
    # Deterministic ascending realistic series ending at 2026-12-18 22:00:00
    history = [580.0 + (i % 12) * 3.5 for i in range(hours_back)]
    return {
        "timestamp": "2026-12-18T22:00:00",
        "temperature": 26.5,
        "humidity": 82.0,
        "intensity_history": history,
        "data_source": "test_fixture",
        "is_live": False,
    }


def test_model_loads_valid_artifact():
    predictor = CarbonPredictor()
    assert predictor.is_ready is True
    assert predictor.load_error is None
    assert predictor.features == EXPECTED_FEATURES
    assert len(predictor.features) == 11
    assert predictor.model.n_features_in_ == 11


def test_missing_or_invalid_artifacts(tmp_path):
    missing = CarbonPredictor(model_path=str(tmp_path / "does_not_exist.pkl"))
    assert missing.is_ready is False
    with pytest.raises(ModelUnavailableError):
        missing.predict(1, context=_sample_context())

    bad_keys_path = tmp_path / "bad_keys.pkl"
    joblib.dump({"only_model": object()}, bad_keys_path)
    bad_keys = CarbonPredictor(model_path=str(bad_keys_path))
    assert bad_keys.is_ready is False
    assert "'model' and 'features'" in bad_keys.load_error

    wrong_order_path = tmp_path / "wrong_order.pkl"
    real_art = joblib.load(CarbonPredictor().model_path)
    joblib.dump(
        {"model": real_art["model"], "features": list(reversed(EXPECTED_FEATURES))},
        wrong_order_path,
    )
    wrong_order = CarbonPredictor(model_path=str(wrong_order_path))
    assert wrong_order.is_ready is False
    assert "Feature mismatch" in wrong_order.load_error


def test_feature_row_exact_order_and_lag_math():
    predictor = CarbonPredictor()
    history = [float(100 + i) for i in range(25)]  # 100..124; index -1 is 124 (t), -25 is 100 (t-24)
    origin = datetime(2026, 12, 19, 14, 0, 0)  # Saturday (weekday=5 -> is_weekend=1)
    row = predictor._build_feature_row(origin, 31.2, 64.0, history)

    assert list(row.columns) == EXPECTED_FEATURES
    assert row.iloc[0]["hour"] == 14
    assert row.iloc[0]["day_of_week"] == 5
    assert row.iloc[0]["month"] == 12
    assert row.iloc[0]["is_weekend"] == 1
    assert row.iloc[0]["temperature"] == 31.2
    assert row.iloc[0]["humidity"] == 64.0
    assert row.iloc[0]["intensity"] == 124.0
    assert row.iloc[0]["intensity_lag_1"] == 123.0
    assert row.iloc[0]["intensity_lag_6"] == 118.0
    assert row.iloc[0]["intensity_lag_24"] == 100.0
    # rolling_6h strictly excludes current t (124.0): mean(118..123) = 120.5
    assert row.iloc[0]["intensity_rolling_6h"] == pytest.approx(np.mean([118, 119, 120, 121, 122, 123]))


def test_next_hour_prediction_deterministic_and_matches_model():
    predictor = CarbonPredictor()
    ctx = _sample_context()
    res1 = predictor.predict(1, context=ctx)
    res2 = predictor.predict(1, context=ctx)

    assert len(res1["data_points"]) == 1
    dp = res1["data_points"][0]
    assert dp["predictedIntensity"] == res2["data_points"][0]["predictedIntensity"]
    assert dp["horizonHours"] == 1
    assert dp["isRecursive"] is False
    assert dp["weatherSource"] == "observed_at_origin"
    assert dp["time"] == "2026-12-18T23:00:00"
    assert "predictionStd" in dp and dp["predictionStd"] >= 0

    X = predictor._build_feature_row(
        datetime.fromisoformat(ctx["timestamp"]),
        ctx["temperature"],
        ctx["humidity"],
        ctx["intensity_history"],
    )
    direct = round(float(predictor.model.predict(X)[0]), 2)
    assert dp["predictedIntensity"] == direct


def test_multi_hour_recursive_updates_history_with_predictions():
    predictor = CarbonPredictor()
    ctx = _sample_context()
    multi = predictor.predict(6, context=ctx, use_direct=False)
    points = multi["data_points"]
    assert len(points) == 6
    assert multi["weatherAssumedConstant"] is True
    assert multi["directHorizonsUsed"] == []
    assert points[0]["isRecursive"] is False
    assert all(p["isRecursive"] is True for p in points[1:])
    assert all(p["weatherSource"] == "persisted_last_observed" for p in points[1:])

    # Verify step 2 equals a fresh 1-hour forecast using unrounded step-1 prediction appended
    X1 = predictor._build_feature_row(
        datetime.fromisoformat(ctx["timestamp"]),
        ctx["temperature"],
        ctx["humidity"],
        ctx["intensity_history"],
    )
    raw_step1 = float(predictor.model.predict(X1)[0])
    ctx2 = dict(ctx)
    ctx2["timestamp"] = (datetime.fromisoformat(ctx["timestamp"]) + timedelta(hours=1)).isoformat()
    ctx2["intensity_history"] = ctx["intensity_history"] + [raw_step1]
    step2_check = predictor.predict(1, context=ctx2)["data_points"][0]
    assert points[1]["predictedIntensity"] == step2_check["predictedIntensity"]


def test_weather_forecast_used_when_provided():
    predictor = CarbonPredictor()
    ctx = _sample_context()
    ctx["weather_forecast"] = [
        {"temperature": 25.0, "humidity": 85.0},
        {"temperature": 24.5, "humidity": 87.0},
    ]
    res = predictor.predict(3, context=ctx)
    assert res["weatherAssumedConstant"] is False
    assert res["data_points"][0]["weatherSource"] == "observed_at_origin"
    assert res["data_points"][1]["weatherSource"] == "provided_forecast"
    assert res["data_points"][2]["weatherSource"] == "provided_forecast"


def test_invalid_inputs_raise_value_error():
    predictor = CarbonPredictor()
    with pytest.raises(ValueError):
        predictor.predict(0, context=_sample_context())

    short = _sample_context(hours_back=10)
    with pytest.raises(ValueError):
        predictor.predict(6, context=short)

    bad_hum = _sample_context()
    bad_hum["humidity"] = 120.0
    with pytest.raises(ValueError):
        predictor.predict(1, context=bad_hum)

    missing_temp = _sample_context()
    del missing_temp["temperature"]
    with pytest.raises(ValueError):
        predictor.predict(1, context=missing_temp)

    nan_hist = _sample_context()
    nan_hist["intensity_history"][-1] = float("nan")
    with pytest.raises(ValueError):
        predictor.predict(1, context=nan_hist)


def test_live_and_spatial_honesty():
    predictor = CarbonPredictor()
    live = predictor.get_live_intensity()
    assert live["status"] == "unavailable"
    assert live["isLive"] is False

    empty_gis = predictor.spatial_interpolation([])
    assert empty_gis["status"] == "unavailable"
    assert empty_gis["grid"] == []

    # Deterministic IDW check with two known points
    pts = [
        {"latitude": 13.0, "longitude": 80.2, "intensity": 400.0},
        {"latitude": 13.1, "longitude": 80.3, "intensity": 600.0},
    ]
    r1 = predictor.spatial_interpolation(pts, grid_resolution=3)
    r2 = predictor.spatial_interpolation(pts, grid_resolution=3)
    assert r1["status"] == "ok"
    assert r1["method"] == "idw"
    assert r1["grid"] == r2["grid"]
    assert r1["grid"][0]["interpolatedIntensity"] == 400.0
    assert r1["grid"][-1]["interpolatedIntensity"] == 600.0


def test_flask_endpoints():
    client = app.test_client()

    health = client.get("/health")
    assert health.status_code == 200
    h = health.get_json()
    assert h["status"] == "healthy"
    assert h["service"] == "carbonwise-ai"
    assert h["modelLoaded"] is True
    assert h["featureCount"] == 11
    assert h["liveDataAvailable"] is False

    for hrs in (1, 6, 12, 24):
        resp = client.get(f"/api/prediction/{hrs}h")
        assert resp.status_code == 200
        body = resp.get_json()
        assert len(body["dataPoints"]) == hrs
        assert body["isLive"] is False
        assert body["dataSource"] == "historical_dataset"
        assert body["features"] == EXPECTED_FEATURES
        for key in ("id", "predictedAt", "bestChargingTime", "bestApplianceTime", "recommendation"):
            assert key in body

    assert client.get("/api/prediction/5h").status_code == 400

    bad_post = client.post("/api/prediction/6h", json={"temperature": 28.0})
    assert bad_post.status_code == 400

    ok_post = client.post("/api/prediction/6h", json=_sample_context())
    assert ok_post.status_code == 200
    assert len(ok_post.get_json()["dataPoints"]) == 6

    live_resp = client.get("/api/prediction/live")
    assert live_resp.status_code == 503
    assert live_resp.get_json()["status"] == "unavailable"
    assert live_resp.get_json()["isLive"] is False

    gis_empty = client.post("/api/gis/interpolate", json={"sensor_data": []})
    assert gis_empty.status_code == 503
    assert gis_empty.get_json()["grid"] == []

    rec = client.get("/api/recommendation?device=EV_CHARGER")
    assert rec.status_code == 200
    assert rec.get_json()["deviceType"] == "EV_CHARGER"
