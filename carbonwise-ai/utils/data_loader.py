"""Data Loader - Fetch carbon and sensor data"""
import logging
from typing import Optional

import requests

from utils.config import Config

logger = logging.getLogger("carbonwise_ai.data_loader")
DEFAULT_TIMEOUT_SECONDS = 10


class DataLoader:
    def __init__(self, timeout: int = DEFAULT_TIMEOUT_SECONDS):
        self.timeout = timeout

    def fetch_live_carbon(self) -> Optional[dict]:
        try:
            resp = requests.get(
                f"{Config.BACKEND_API_URL}/api/consumer/carbon/live",
                timeout=self.timeout,
            )
            resp.raise_for_status()
            return resp.json()
        except Exception as exc:
            logger.warning("Failed to fetch live carbon intensity: %s", exc)
            return None

    def fetch_carbon_history(self, days: int = 30) -> list:
        try:
            resp = requests.get(
                f"{Config.BACKEND_API_URL}/api/consumer/carbon/history",
                params={"days": days},
                timeout=self.timeout,
            )
            resp.raise_for_status()
            data = resp.json()
            return data if isinstance(data, list) else []
        except Exception as exc:
            logger.warning("Failed to fetch carbon history: %s", exc)
            return []

    def fetch_sensor_data(self) -> list:
        try:
            resp = requests.get(
                f"{Config.BACKEND_API_URL}/api/sensor/live",
                timeout=self.timeout,
            )
            resp.raise_for_status()
            data = resp.json()
            return data if isinstance(data, list) else []
        except Exception as exc:
            logger.warning("Failed to fetch sensor data: %s", exc)
            return []
