"""
TEST FIXTURE ONLY — verifies the ESP32 -> MQTT Gateway -> Spring Boot /api/sensor/data
contract without hardware or live telemetry. Never represents real sensor readings.
"""
import importlib.util
import os
from unittest.mock import MagicMock

GATEWAY_PATH = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "gateway",
    "mqtt_gateway.py",
)
spec = importlib.util.spec_from_file_location("mqtt_gateway", GATEWAY_PATH)
gw = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gw)


def test_valid_fixture_sensor_payload_accepted():
    fixture = {
        "sensorId": "TEST_FIXTURE_NODE_01",
        "co2": 420.0,
        "pm25": 18.5,
        "pm10": 32.0,
        "temperature": 29.5,
        "humidity": 65.0,
        "timestamp": "2026-12-20T12:00:00",
    }
    ok, normalized, err = gw.validate_sensor_payload(fixture)
    assert ok is True
    assert err is None
    assert normalized["sensorId"] == "TEST_FIXTURE_NODE_01"
    assert normalized["co2"] == 420.0


def test_missing_or_invalid_sensor_readings_rejected():
    # Missing sensorId
    ok, _, _ = gw.validate_sensor_payload({"co2": 400, "pm25": 10, "pm10": 20, "temperature": 25, "humidity": 50})
    assert ok is False

    # Missing PM2.5 (e.g. PMS5003 absent -> null, must NOT be fabricated)
    ok, _, _ = gw.validate_sensor_payload({"sensorId": "n1", "co2": 400, "pm25": None, "pm10": None, "temperature": 25, "humidity": 50})
    assert ok is False

    # Out-of-range humidity / negative CO2 / NaN
    ok, _, _ = gw.validate_sensor_payload({"sensorId": "n1", "co2": -1, "pm25": 10, "pm10": 20, "temperature": 25, "humidity": 50})
    assert ok is False
    ok, _, _ = gw.validate_sensor_payload({"sensorId": "n1", "co2": 400, "pm25": 10, "pm10": 20, "temperature": 25, "humidity": 120})
    assert ok is False
    ok, _, _ = gw.validate_sensor_payload({"sensorId": "n1", "co2": float("nan"), "pm25": 10, "pm10": 20, "temperature": 25, "humidity": 50})
    assert ok is False

    # Invalid timestamp
    ok, _, _ = gw.validate_sensor_payload({
        "sensorId": "n1", "co2": 400, "pm25": 10, "pm10": 20, "temperature": 25, "humidity": 50, "timestamp": "not-a-date"
    })
    assert ok is False


def test_forward_sensor_data_sends_api_key_and_handles_failure():
    fixture = {
        "sensorId": "TEST_FIXTURE_NODE_01",
        "co2": 420.0,
        "pm25": 18.5,
        "pm10": 32.0,
        "temperature": 29.5,
        "humidity": 65.0,
    }
    session = MagicMock()
    session.post.return_value = MagicMock(status_code=200)
    assert gw.forward_sensor_data(fixture, backend_url="http://backend.local", api_key="fixture-key", session=session) is True
    session.post.assert_called_once()
    args, kwargs = session.post.call_args
    assert args[0] == "http://backend.local/api/sensor/data"
    assert kwargs["headers"]["X-API-Key"] == "fixture-key"
    assert kwargs["timeout"] > 0

    session.post.return_value = MagicMock(status_code=503)
    assert gw.forward_sensor_data(fixture, backend_url="http://backend.local", api_key="fixture-key", session=session) is False
