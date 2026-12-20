"""Automated production-readiness API and environment audit tests."""
import json
import os
import subprocess
import sys

import pandas as pd
import pytest

from api.app import app


def _project_dir():
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def test_flask_debug_disabled():
    assert app.debug is False


def test_fresh_process_loads_models_from_unrelated_cwd(tmp_path):
    env = os.environ.copy()
    env["PYTHONPATH"] = _project_dir()
    code = (
        "import json; "
        "from prediction.predictor import CarbonPredictor; "
        "p = CarbonPredictor(); "
        "print(json.dumps({'ready': p.is_ready, 'direct': sorted(p.direct_models.keys()), 'errs': p.direct_load_errors}))"
    )
    proc = subprocess.run(
        [sys.executable, "-c", code],
        cwd=str(tmp_path),
        env=env,
        capture_output=True,
        text=True,
        timeout=60,
        check=True,
    )
    data = json.loads(proc.stdout.strip())
    assert data["ready"] is True
    assert data["direct"] == [6, 12, 24]
    assert data["errs"] == {}


def test_invalid_prediction_payloads_and_unsupported_horizons():
    client = app.test_client()

    for bad_window in (0, 5, 48):
        assert client.get(f"/api/prediction/{bad_window}h").status_code == 400
    for bad_route in ("-1h", "abch"):
        assert client.get(f"/api/prediction/{bad_route}").status_code == 404

    valid_hist = json.dumps([600.0] * 25).encode()
    invalid_bodies = [
        b"",
        b"{not json",
        b"[]",
        b"{}",
        b'{"timestamp":"2026-12-18T22:00:00","temperature":NaN,"humidity":80,"intensity_history":' + valid_hist + b"}",
        b'{"timestamp":"2026-12-18T22:00:00","temperature":25,"humidity":Infinity,"intensity_history":' + valid_hist + b"}",
        b'{"timestamp":"2026-12-18T22:00:00","temperature":true,"humidity":80,"intensity_history":' + valid_hist + b"}",
        b'{"timestamp":"not-a-date","temperature":25,"humidity":80,"intensity_history":' + valid_hist + b"}",
        b'{"timestamp":"2026-12-18T22:00:00","temperature":25,"humidity":80,"intensity_history":[600.0]}',
        b'{"timestamp":"2026-12-18T22:00:00","temperature":25,"humidity":80,"intensity_history":"wrong"}',
    ]
    for raw in invalid_bodies:
        resp = client.post("/api/prediction/6h", data=raw, content_type="application/json")
        assert resp.status_code == 400, f"Expected 400 for {raw!r}, got {resp.status_code}"
        assert "error" in resp.get_json()


def test_gis_method_and_edge_case_validation():
    client = app.test_client()
    assert client.get("/api/gis/interpolate").status_code == 405

    for raw in (
        b'{"sensor_data":[{"latitude":13.0,"longitude":80.2,"intensity":NaN}]}',
        b'{"sensor_data":[{"latitude":13.0,"longitude":80.2,"intensity":Infinity}]}',
        b'{"sensor_data":[{"latitude":13.0,"longitude":80.2,"intensity":"bad"}]}',
        b'{"sensor_data":[{"latitude":13.0,"longitude":80.2,"intensity":500}],"grid_resolution":999}',
        b'{"sensor_data":[{"latitude":13.0,"longitude":80.2,"intensity":500}],"grid_resolution":true}',
        b'{"sensor_data":[{"latitude":13.0,"longitude":80.2,"intensity":500}],"grid_resolution":"bad"}',
    ):
        resp = client.post("/api/gis/interpolate", data=raw, content_type="application/json")
        assert resp.status_code == 400, f"Expected 400 for {raw!r}, got {resp.status_code}"


def test_honest_unavailable_live_and_empty_sensor_csv():
    client = app.test_client()
    live = client.get("/api/prediction/live")
    assert live.status_code == 503
    lbody = live.get_json()
    assert lbody["status"] == "unavailable"
    assert lbody["isLive"] is False

    health = client.get("/health").get_json()
    assert health["liveDataAvailable"] is False

    sensor_csv = os.path.join(_project_dir(), "datasets", "sensor_readings.csv")
    df_sensor = pd.read_csv(sensor_csv)
    assert len(df_sensor) == 0


def test_prediction_schema_consistency_across_horizons():
    client = app.test_client()
    top_key_sets = []
    base_pt_keys = {
        "forecastStrategy", "horizonHours", "isRecursive", "modelArtifact",
        "predictedIntensity", "predictionStd", "time", "weatherSource",
    }
    blend_extra_keys = {
        "blendWeights", "blendedPrediction", "directModelPrediction", "persistencePrediction",
    }
    for h in (1, 6, 12, 24):
        body = client.get(f"/api/prediction/{h}h").get_json()
        top_key_sets.append(set(body.keys()))
        assert len(body["dataPoints"]) == h
        for dp in body["dataPoints"]:
            if h == 24 and dp["horizonHours"] == 24:
                assert set(dp.keys()) == base_pt_keys | blend_extra_keys
            else:
                assert set(dp.keys()) == base_pt_keys
            assert isinstance(dp["predictedIntensity"], (int, float))
            assert isinstance(dp["horizonHours"], int)
            assert isinstance(dp["isRecursive"], bool)
    assert all(ks == top_key_sets[0] for ks in top_key_sets)
