"""
CarbonWise MQTT Gateway for Raspberry Pi
Bridge between MQTT broker and Spring Boot backend API.

All broker/API settings are read from environment variables; no secrets are hardcoded.
"""
import json
import logging
import math
import os
import threading
from datetime import datetime, timezone
from typing import Any, Dict, Optional, Tuple

try:
    import paho.mqtt.client as mqtt
except ImportError:  # pragma: no cover - allows contract helper tests without paho installed
    mqtt = None

import requests

logging.basicConfig(
    level=os.getenv("LOG_LEVEL", "INFO"),
    format="%(asctime)s %(levelname)s %(name)s: %(message)s",
)
logger = logging.getLogger("CarbonWise-Gateway")

MQTT_BROKER = os.getenv("MQTT_BROKER", "mqtt.carbonwise.in")
MQTT_PORT = int(os.getenv("MQTT_PORT", "8883"))
MQTT_CLIENT_ID = os.getenv("MQTT_CLIENT_ID", "rpi_gateway_01")
MQTT_USERNAME = os.getenv("MQTT_USERNAME", "")
MQTT_PASSWORD = os.getenv("MQTT_PASSWORD", "")
MQTT_USE_TLS = os.getenv("MQTT_USE_TLS", "true").lower() in ("1", "true", "yes")
MQTT_CA_CERT = os.getenv("MQTT_CA_CERT", "")

BACKEND_API_URL = os.getenv("BACKEND_API_URL", "https://carbonwise-application.onrender.com").rstrip("/")
IOT_API_KEY = os.getenv("IOT_API_KEY", "")
HTTP_TIMEOUT_SECONDS = int(os.getenv("HTTP_TIMEOUT_SECONDS", "10"))

SENSOR_DATA_TOPIC = os.getenv("SENSOR_DATA_TOPIC", "carbonwise/sensor/data")
DEVICE_CONTROL_TOPIC = os.getenv("DEVICE_CONTROL_TOPIC", "carbonwise/device/control")
DEVICE_STATUS_TOPIC = os.getenv("DEVICE_STATUS_TOPIC", "carbonwise/device/status")

FIELD_LIMITS = {
    "co2": (0.0, 50000.0),
    "pm25": (0.0, 2000.0),
    "pm10": (0.0, 2000.0),
    "temperature": (-50.0, 85.0),
    "humidity": (0.0, 100.0),
}


def validate_sensor_payload(data: Any) -> Tuple[bool, Optional[Dict[str, Any]], Optional[str]]:
    """Validate incoming ESP32 sensor JSON against Spring Boot SensorDTO contract."""
    if not isinstance(data, dict):
        return False, None, "Payload must be a JSON object."

    sensor_id = data.get("sensorId")
    if not isinstance(sensor_id, str) or not sensor_id.strip():
        return False, None, "Missing or invalid 'sensorId'."

    normalized: Dict[str, Any] = {"sensorId": sensor_id.strip()}
    for field, (low, high) in FIELD_LIMITS.items():
        val = data.get(field)
        if val is None or isinstance(val, bool):
            return False, None, f"Missing or invalid numeric field '{field}'."
        try:
            num = float(val)
        except (TypeError, ValueError):
            return False, None, f"Field '{field}' must be numeric."
        if not math.isfinite(num) or num < low or num > high:
            return False, None, f"Field '{field}' out of valid range [{low}, {high}]."
        normalized[field] = num

    raw_ts = data.get("timestamp")
    if raw_ts is not None:
        if not isinstance(raw_ts, str):
            return False, None, "Field 'timestamp' must be an ISO-8601 string."
        try:
            parsed_ts = datetime.fromisoformat(raw_ts.replace("Z", "+00:00")).replace(tzinfo=None)
            normalized["timestamp"] = parsed_ts.isoformat(timespec="seconds")
        except ValueError:
            return False, None, "Field 'timestamp' is not a valid ISO-8601 timestamp."

    return True, normalized, None


def forward_sensor_data(
    payload: Dict[str, Any],
    backend_url: str = BACKEND_API_URL,
    api_key: str = IOT_API_KEY,
    timeout: int = HTTP_TIMEOUT_SECONDS,
    session: Any = None,
) -> bool:
    """POST validated sensor telemetry to Spring Boot /api/sensor/data."""
    headers = {"Content-Type": "application/json", "Accept": "application/json"}
    if api_key:
        headers["X-API-Key"] = api_key
    http_client = session or requests
    try:
        resp = http_client.post(
            f"{backend_url.rstrip('/')}/api/sensor/data",
            json=payload,
            headers=headers,
            timeout=timeout,
        )
        if 200 <= resp.status_code < 300:
            return True
        logger.warning(
            "Backend rejected sensor data for %s (HTTP %s)",
            payload.get("sensorId"),
            resp.status_code,
        )
        return False
    except Exception as exc:
        logger.warning("Failed to forward sensor data for %s: %s", payload.get("sensorId"), exc)
        return False


class MQTTGateway:
    def __init__(self):
        if mqtt is None:
            raise RuntimeError("paho-mqtt is required to run MQTTGateway.")
        if hasattr(mqtt, "CallbackAPIVersion"):
            self.client = mqtt.Client(
                mqtt.CallbackAPIVersion.VERSION1,
                client_id=MQTT_CLIENT_ID,
            )
        else:
            self.client = mqtt.Client(MQTT_CLIENT_ID)
        if MQTT_USERNAME:
            self.client.username_pw_set(MQTT_USERNAME, MQTT_PASSWORD)
        if MQTT_USE_TLS:
            if MQTT_CA_CERT:
                self.client.tls_set(ca_certs=MQTT_CA_CERT)
            else:
                self.client.tls_set()
        self.client.on_connect = self._on_connect
        self.client.on_message = self._on_message
        self.client.on_disconnect = self._on_disconnect
        self._stop_event = threading.Event()

    def connect(self):
        self.client.reconnect_delay_set(min_delay=2, max_delay=60)
        self.client.connect(MQTT_BROKER, MQTT_PORT, 60)
        self.client.loop_start()
        logger.info("MQTT Gateway connecting to %s:%s (TLS=%s)", MQTT_BROKER, MQTT_PORT, MQTT_USE_TLS)

    def _on_connect(self, client, userdata, flags, rc):
        if rc == 0:
            logger.info("MQTT Gateway connected (rc=0)")
            client.subscribe(SENSOR_DATA_TOPIC, qos=1)
            client.subscribe(DEVICE_CONTROL_TOPIC, qos=1)
        else:
            logger.error("MQTT connection refused with code %s", rc)

    def _on_disconnect(self, client, userdata, rc):
        if rc != 0:
            logger.warning("Unexpected MQTT disconnect (rc=%s); automatic reconnect enabled", rc)

    def _on_message(self, client, userdata, msg):
        try:
            payload = json.loads(msg.payload.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            logger.error("Invalid JSON payload on topic %s", msg.topic)
            return

        if msg.topic == SENSOR_DATA_TOPIC:
            self._handle_sensor_data(payload)
        elif msg.topic == DEVICE_CONTROL_TOPIC:
            self._handle_device_control(payload)

    def _handle_sensor_data(self, data: Any):
        ok, normalized, err = validate_sensor_payload(data)
        if not ok or normalized is None:
            logger.warning("Dropping invalid sensor payload: %s", err)
            return
        forwarded = forward_sensor_data(normalized)
        if forwarded:
            logger.info("Forwarded sensor reading for %s", normalized["sensorId"])

    def _handle_device_control(self, data: Any):
        if not isinstance(data, dict):
            logger.warning("Dropping non-object device control payload")
            return
        device_id = data.get("deviceId")
        action = data.get("action")
        if not device_id or action not in ("ON", "OFF"):
            logger.warning("Dropping invalid device control command: deviceId=%r action=%r", device_id, action)
            return
        logger.info("Device control: %s -> %s", device_id, action)
        status = {
            "deviceId": str(device_id),
            "status": action,
            "timestamp": datetime.now(timezone.utc).replace(tzinfo=None).isoformat(timespec="seconds"),
        }
        self.client.publish(DEVICE_STATUS_TOPIC, json.dumps(status), qos=1)

    def run_forever(self):
        self.connect()
        try:
            while not self._stop_event.is_set():
                self._stop_event.wait(timeout=1.0)
        except KeyboardInterrupt:
            self.disconnect()

    def disconnect(self):
        self._stop_event.set()
        self.client.loop_stop()
        self.client.disconnect()


if __name__ == "__main__":
    gateway = MQTTGateway()
    gateway.run_forever()
