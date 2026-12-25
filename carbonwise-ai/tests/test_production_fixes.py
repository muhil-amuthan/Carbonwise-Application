"""Automated tests for batch-1 production-readiness fixes (AUD-01/02/03/07/08)."""
import concurrent.futures
import glob
import os
import shutil
import time
from unittest.mock import patch

import joblib
import pandas as pd
import pytest

from api.app import app
from prediction.predictor import EXPECTED_FEATURES, CarbonPredictor


def _project_dir():
    return os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def test_runtime_all_production_models_load_and_match_sklearn():
    model_dir = os.path.join(_project_dir(), "saved_models")
    paths = sorted(glob.glob(os.path.join(model_dir, "*.pkl")))
    assert len(paths) == 5
    for p in paths:
        art = joblib.load(p)
        assert art["features"] == EXPECTED_FEATURES
        assert art["model"].n_features_in_ == len(EXPECTED_FEATURES)
        assert art["model"].__getstate__().get("_sklearn_version") == "1.9.0"


def test_cors_allowlist_accepts_trusted_and_rejects_untrusted_origins():
    client = app.test_client()
    trusted = [
        "http://localhost:3000",
        "http://127.0.0.1:8080",
        "https://carbonwise-application.onrender.com",
        "https://carbonwise.in",
        "https://api.carbonwise.in",
        "https://demo-123.app.github.dev",
    ]
    for origin in trusted:
        resp = client.get("/health", headers={"Origin": origin})
        assert resp.status_code == 200
        assert resp.headers.get("Access-Control-Allow-Origin") == origin

    untrusted = [
        "https://evil.example.com",
        "https://evil.carbonwise.in.attacker.com",
        "https://notcarbonwise.in",
        "https://random.onrender.com",
    ]
    for origin in untrusted:
        resp = client.get("/health", headers={"Origin": origin})
        assert resp.status_code == 200
        assert resp.headers.get("Access-Control-Allow-Origin") is None


def test_json_error_handlers_for_404_405_413_and_500_without_leaking_details():
    client = app.test_client()

    r404 = client.get("/api/prediction/abch")
    assert r404.status_code == 404
    assert r404.is_json and r404.get_json()["status"] == 404

    r405 = client.get("/api/gis/interpolate")
    assert r405.status_code == 405
    assert r405.is_json and r405.get_json()["status"] == 405

    # Exceed 1 MiB default MAX_CONTENT_LENGTH across all POST endpoints
    oversized = b'{"x":"' + (b"a" * (app.config["MAX_CONTENT_LENGTH"] + 1024)) + b'"}'
    for ep in ("/api/prediction/6h", "/api/recommendation", "/api/gis/interpolate"):
        r413 = client.post(ep, data=oversized, content_type="application/json")
        assert r413.status_code == 413, f"Expected 413 for {ep}, got {r413.status_code}"
        assert r413.is_json and r413.get_json()["status"] == 413

    # Simulated internal exception must NOT leak secret message to client
    with patch("api.app.predictor.predict", side_effect=RuntimeError("SECRET_DB_PASSWORD_123")):
        r500 = client.get("/api/prediction/6h")
        assert r500.status_code == 500
        assert r500.is_json
        body = r500.get_json()
        assert body == {"error": "Internal server error.", "status": 500}
        assert "SECRET_DB_PASSWORD_123" not in r500.get_data(as_text=True)


def test_invalid_type_status_codes_400_vs_unavailable_503():
    client = app.test_client()

    # Wrong types -> HTTP 400
    assert client.post("/api/gis/interpolate", json={"sensor_data": "not-a-list"}).status_code == 400
    assert client.post("/api/gis/interpolate", json={"sensor_data": {"a": 1}}).status_code == 400
    assert client.post("/api/recommendation", json={"prediction": "bad"}).status_code == 400
    assert client.post("/api/recommendation", json={"prediction": None}).status_code == 400
    assert client.post("/api/recommendation", json={"prediction": [1, 2]}).status_code == 400

    # Valid container types with empty/unavailable data -> HTTP 503
    assert client.post("/api/gis/interpolate", json={"sensor_data": []}).status_code == 503
    assert client.post("/api/recommendation", json={"device": "EV_CHARGER", "prediction": {"data_points": []}}).status_code == 503


def test_dataset_context_cache_hit_isolation_and_invalidation(tmp_path):
    src_csv = os.path.join(_project_dir(), "datasets", "carbon_intensity_hourly.csv")
    temp_csv = tmp_path / "hourly_copy.csv"
    shutil.copyfile(src_csv, temp_csv)

    predictor = CarbonPredictor(dataset_path=str(temp_csv))

    # First read -> miss
    ctx1 = predictor._load_latest_dataset_context()
    assert predictor._context_cache_misses == 1
    assert predictor._context_cache_hits == 0
    orig_last = ctx1["intensity_history"][-1]

    # Mutate returned object -> must NOT corrupt cache
    ctx1["intensity_history"][-1] = -9999.0
    ctx1["temperature"] = -99.0

    # Second read -> cache hit, pd.read_csv must NOT be called, cached values untouched
    with patch("prediction.predictor.pd.read_csv", side_effect=AssertionError("Should not re-read CSV")):
        ctx2 = predictor._load_latest_dataset_context()
    assert predictor._context_cache_misses == 1
    assert predictor._context_cache_hits == 1
    assert ctx2["intensity_history"][-1] == orig_last
    assert ctx2["temperature"] != -99.0

    # Modify CSV by appending one new valid hour and bumping mtime -> cache invalidates!
    df_tail = pd.read_csv(temp_csv).tail(1).copy()
    new_ts = pd.Timestamp(df_tail["timestamp"].iloc[0]) + pd.Timedelta(hours=1)
    df_tail["timestamp"] = new_ts.strftime("%Y-%m-%d %H:%M:%S")
    df_tail["intensity"] = 612.34
    with open(temp_csv, "a", encoding="utf-8", newline="\n") as f:
        df_tail.to_csv(f, header=False, index=False)
    st = os.stat(temp_csv)
    os.utime(temp_csv, ns=(st.st_atime_ns, st.st_mtime_ns + 1_000_000_000))

    ctx3 = predictor._load_latest_dataset_context()
    assert predictor._context_cache_misses == 2
    assert ctx3["timestamp"] == new_ts.to_pydatetime()
    assert ctx3["intensity_history"][-1] == pytest.approx(612.34)


def test_dataset_context_cache_thread_safety():
    predictor = CarbonPredictor()
    n_threads = 16

    def _call(_):
        return predictor._load_latest_dataset_context()

    with concurrent.futures.ThreadPoolExecutor(max_workers=n_threads) as pool:
        results = list(pool.map(_call, range(n_threads)))

    assert predictor._context_cache_misses == 1
    assert predictor._context_cache_hits == n_threads - 1
    first = results[0]
    for res in results[1:]:
        assert res["timestamp"] == first["timestamp"]
        assert res["intensity_history"] == first["intensity_history"]
        assert res["temperature"] == first["temperature"]
        assert res["humidity"] == first["humidity"]


def test_prediction_parity_after_caching():
    client = app.test_client()
    expected = {
        1: [716.38],
        6: [716.38, 718.86, 720.47, 720.95, 719.2, 720.64],
        12: [716.38, 718.86, 720.47, 720.95, 719.2, 720.64, 694.09, 663.43, 626.59, 584.44, 553.0, 518.21],
        24: [716.38, 718.86, 720.47, 720.95, 719.2, 720.64, 694.09, 663.43, 626.59, 584.44, 553.0, 518.21, 518.91, 512.99, 533.54, 567.91, 617.39, 656.51, 653.37, 661.01, 677.27, 685.54, 690.1, 709.82],
    }
    for h, vals in expected.items():
        got = [dp["predictedIntensity"] for dp in client.get(f"/api/prediction/{h}h").get_json()["dataPoints"]]
        assert got == vals


def test_app_env_parsing_and_strict_body_validation(monkeypatch):
    from api.app import _load_allowed_origins, _parse_positive_int_env

    # Invalid regex must not crash origin loader; wildcard "*" must be ignored
    monkeypatch.setenv("ALLOWED_ORIGINS", "*,^[invalid(,https://carbonwise.in")
    origins = _load_allowed_origins()
    assert origins == ["https://carbonwise.in"]

    # Invalid/out-of-range numeric env vars fall back safely
    monkeypatch.setenv("TEST_PORT_ENV", "not-a-number")
    assert _parse_positive_int_env("TEST_PORT_ENV", 5000, min_value=1, max_value=65535) == 5000
    monkeypatch.setenv("TEST_PORT_ENV", "99999")
    assert _parse_positive_int_env("TEST_PORT_ENV", 5000, min_value=1, max_value=65535) == 5000

    client = app.test_client()
    assert client.post("/api/prediction/6h", json=[1, 2, 3]).status_code == 400
    assert client.post("/api/recommendation", json={"device": 123, "prediction": {"data_points": []}}).status_code == 400
    assert client.get("/health").get_json()["datasetAvailable"] is True
