"""Tests for forecast-driven CarbonRecommender and /api/recommendation API."""
from datetime import datetime, timedelta

import pytest

from api.app import app
from recommendation.recommender import CarbonRecommender


def _make_forecast(values, start="2026-12-19T00:00:00"):
    base = datetime.fromisoformat(start)
    return {
        "data_points": [
            {"time": (base + timedelta(hours=i)).isoformat(), "predictedIntensity": v}
            for i, v in enumerate(values)
        ]
    }


def test_selects_lowest_intensity_without_hardcoded_thresholds():
    # All values are > 450 gCO2eq/kWh (typical Indian grid night/day range).
    # Old <150/<300 logic returned "Not available".
    values = [700.0, 680.0, 640.0, 500.0, 480.0, 490.0, 510.0, 620.0]
    rec = CarbonRecommender().get_recommendation(_make_forecast(values))

    assert rec["status"] == "ok"
    # Best single hour: index 4 (04:00 - 05:00, 480.0)
    assert rec["best_hour"]["window"] == "04:00 - 05:00"
    assert rec["best_hour"]["averageIntensity"] == 480.0
    assert rec["bestHour"] == rec["best_hour"]
    # Best 4h EV window: indices 3..6 -> mean(500, 480, 490, 510) = 495.0
    assert rec["best_charging_time"] == "03:00 - 07:00"
    assert rec["bestChargingTime"] == rec["best_charging_time"]
    assert rec["ev_charger"]["averageIntensity"] == 495.0
    assert rec["evCharger"] == rec["ev_charger"]
    # Best 2h appliance window: indices 4..5 -> mean(480, 490) = 485.0
    assert rec["best_appliance_time"] == "04:00 - 06:00"
    assert rec["bestApplianceTime"] == rec["best_appliance_time"]
    assert rec["appliance"]["averageIntensity"] == 485.0
    assert rec["applianceWindow"] == rec["appliance"]
    assert rec["planningWindowHours"] == rec["planning_window_hours"] == 8
    assert rec["summary"] == rec["text"]
    assert "30%" not in rec["text"]


def test_savings_math_against_window_average_baseline():
    values = [600.0, 600.0, 400.0, 400.0, 400.0, 400.0]  # mean = 466.6667
    rec = CarbonRecommender().get_recommendation(_make_forecast(values))
    baseline = sum(values) / len(values)
    selected = 400.0
    expected_diff = round(baseline - selected, 2)
    expected_pct = round((baseline - selected) / baseline * 100.0, 2)

    assert rec["baseline"]["method"] == "window_average"
    assert rec["baseline"]["intensity"] == round(baseline, 2)
    assert rec["ev_charger"]["savingGco2eqPerKwh"] == expected_diff
    assert rec["ev_charger"]["estimatedCarbonSavingPercent"] == expected_pct
    assert rec["estimated_carbon_saving_percent"] == expected_pct
    assert rec["estimatedCarbonSavingPercent"] == expected_pct
    assert rec["estimated_carbon_saving_gco2eq_kwh"] == expected_diff
    assert rec["estimatedCarbonSavingGco2eqPerKwh"] == expected_diff


def test_flat_forecast_reports_zero_savings_not_fabricated_percent():
    values = [550.0] * 6
    rec = CarbonRecommender().get_recommendation_for_device(
        "EV_CHARGER", prediction=_make_forecast(values)
    )
    assert rec["status"] == "ok"
    assert rec["estimatedCarbonSavingPercent"] == 0.0
    assert rec["savingGco2eqPerKwh"] == 0.0
    assert "0.00% difference" in rec["estimatedCarbonSaving"]
    assert "~30%" not in rec["estimatedCarbonSaving"]


def test_negative_saving_relative_to_short_window_average_reads_cleanly():
    # Lows at opposite ends of a 6h window mean every contiguous 4h block exceeds the 6h mean
    values = [700.0, 720.0, 730.0, 730.0, 720.0, 695.0]
    rec = CarbonRecommender().get_recommendation_for_device(
        "EV_CHARGER", prediction=_make_forecast(values)
    )
    assert rec["status"] == "ok"
    assert rec["estimatedCarbonSavingPercent"] < 0
    assert "higher" in rec["estimatedCarbonSaving"]
    assert "reduction" not in rec["estimatedCarbonSaving"]


def test_midnight_wrap_and_non_contiguous_gap_handling():
    # Window crossing midnight: 22:00..02:00
    pts_wrap = _make_forecast([700.0, 500.0, 490.0, 480.0, 510.0, 720.0], start="2026-12-19T21:00:00")
    rec_wrap = CarbonRecommender().get_recommendation_for_device("EV_CHARGER", prediction=pts_wrap)
    assert rec_wrap["status"] == "ok"
    assert rec_wrap["idealWindow"] == "22:00 - 02:00"
    assert rec_wrap["startTime"] == "2026-12-19T22:00:00"
    assert rec_wrap["endTime"] == "2026-12-20T02:00:00"

    # Non-contiguous gap prevents spanning across missing hours
    gapped = {
        "data_points": [
            {"time": "2026-12-19T00:00:00", "predictedIntensity": 400.0},
            {"time": "2026-12-19T01:00:00", "predictedIntensity": 400.0},
            # Missing 02:00!
            {"time": "2026-12-19T03:00:00", "predictedIntensity": 400.0},
            {"time": "2026-12-19T04:00:00", "predictedIntensity": 400.0},
        ]
    }
    rec_gap = CarbonRecommender().get_recommendation_for_device("EV_CHARGER", prediction=gapped)
    assert rec_gap["status"] == "unavailable"
    assert rec_gap["idealWindow"] is None
    assert rec_gap["estimatedCarbonSavingPercent"] is None


def test_missing_or_invalid_forecasts_return_unavailable():
    r = CarbonRecommender()
    for bad in (
        None,
        {},
        {"data_points": []},
        {"data_points": [{"time": "bad-date", "predictedIntensity": 500}]},
        {"data_points": [{"time": "2026-12-19T00:00:00", "predictedIntensity": float("nan")}]},
        {"data_points": [{"time": "2026-12-19T00:00:00", "predictedIntensity": -10.0}]},
        {"data_points": [{"time": "2026-12-19T00:00:00", "predictedIntensity": "oops"}]},
        {"data_points": [{"time": "2026-12-19T00:00:00", "predictedIntensity": True}]},
    ):
        res = r.get_recommendation(bad)
        assert res["status"] == "unavailable"
        assert res["best_charging_time"] == "Not available"
        assert res["bestChargingTime"] == "Not available"
        assert res["best_appliance_time"] == "Not available"
        assert res["bestApplianceTime"] == "Not available"
        assert res["bestHour"] is None
        assert res["evCharger"] is None
        assert res["applianceWindow"] is None
        assert res["estimated_carbon_saving_percent"] is None
        assert res["estimatedCarbonSavingPercent"] is None
        assert res["estimatedCarbonSavingGco2eqPerKwh"] is None
        assert res["planningWindowHours"] == 0
        assert res["summary"] == res["text"]

    # Direct device call without forecast data must return unavailable (never mock window)
    dev_no_pred = r.get_recommendation_for_device("EV_CHARGER")
    assert dev_no_pred["status"] == "unavailable"
    assert dev_no_pred["idealWindow"] is None
    assert dev_no_pred["estimatedCarbonSaving"] is None


def test_zero_baseline_and_unknown_device_profile():
    r = CarbonRecommender()
    zero_rec = r.get_recommendation_for_device(
        "WASHING_MACHINE", prediction=_make_forecast([0.0, 0.0, 0.0, 0.0])
    )
    assert zero_rec["status"] == "ok"
    assert zero_rec["estimatedCarbonSavingPercent"] is None

    unknown = r.get_recommendation_for_device(
        "UNKNOWN_APPLIANCE", prediction=_make_forecast([600.0, 500.0, 550.0])
    )
    assert unknown["status"] == "ok"
    assert unknown["usedDefaultProfile"] is True
    assert unknown["durationHours"] == 1
    assert unknown["idealWindow"] == "01:00 - 02:00"


def test_api_recommendation_supports_6_12_24h_and_validates_inputs():
    client = app.test_client()

    for hours in (6, 12, 24):
        resp = client.get(f"/api/recommendation?device=EV_CHARGER&hours={hours}")
        assert resp.status_code == 200
        body = resp.get_json()
        assert body["status"] == "ok"
        assert body["deviceType"] == "EV_CHARGER"
        assert body["durationHours"] == 4
        assert body["planningWindowHours"] == hours
        assert body["baselineMethod"] == "window_average"
        assert body["isLive"] is False
        assert body["dataSource"] == "historical_dataset"
        assert body["estimatedCarbonSavingPercent"] is not None
        assert "~30%" not in body["estimatedCarbonSaving"]
        assert body["idealWindow"] is not None

        # Verify prediction endpoint exposes dynamic recommendation details too
        pred_resp = client.get(f"/api/prediction/{hours}h")
        assert pred_resp.status_code == 200
        pred_body = pred_resp.get_json()
        assert pred_body["recommendationStatus"] == "ok"
        assert pred_body["bestChargingTime"] != "Not available"
        assert pred_body["bestApplianceTime"] != "Not available"
        assert pred_body["baselineMethod"] == "window_average"
        assert pred_body["estimatedCarbonSavingPercent"] == body["estimatedCarbonSavingPercent"]
        details = pred_body["recommendationDetails"]
        assert details["bestChargingTime"] == details["best_charging_time"]
        assert details["bestApplianceTime"] == details["best_appliance_time"]
        assert details["bestHour"] == details["best_hour"]
        assert details["evCharger"] == details["ev_charger"]
        assert details["applianceWindow"] == details["appliance"]
        assert details["estimatedCarbonSavingPercent"] == details["estimated_carbon_saving_percent"]
        assert details["estimatedCarbonSavingGco2eqPerKwh"] == details["estimated_carbon_saving_gco2eq_kwh"]
        assert details["planningWindowHours"] == details["planning_window_hours"] == hours
        assert details["summary"] == details["text"]

    # Too short forecast for 4h EV_CHARGER -> 503 unavailable
    short_resp = client.get("/api/recommendation?device=EV_CHARGER&hours=1")
    assert short_resp.status_code == 503
    assert short_resp.get_json()["status"] == "unavailable"

    # Invalid window -> 400
    assert client.get("/api/recommendation?device=EV_CHARGER&hours=7").status_code == 400
    assert client.get("/api/recommendation?device=EV_CHARGER&hours=abc").status_code == 400

    # POST with explicit prediction payload works deterministically
    post_ok = client.post(
        "/api/recommendation",
        json={
            "device": "WASHING_MACHINE",
            "hours": 6,
            "prediction": _make_forecast([700.0, 680.0, 500.0, 480.0, 650.0, 690.0]),
        },
    )
    assert post_ok.status_code == 200
    pbody = post_ok.get_json()
    assert pbody["idealWindow"] == "02:00 - 04:00"
    assert pbody["averageIntensity"] == 490.0

    # POST with invalid/empty prediction -> 503 unavailable
    post_unavail = client.post(
        "/api/recommendation",
        json={"device": "EV_CHARGER", "prediction": {"data_points": []}},
    )
    assert post_unavail.status_code == 503
    assert post_unavail.get_json()["status"] == "unavailable"

    # POST missing both prediction and context -> 400
    assert client.post("/api/recommendation", json={"device": "EV_CHARGER"}).status_code == 400
