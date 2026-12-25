"""Carbon Recommendation Engine - Forecast-Driven Scheduling & Savings"""
import math
from datetime import datetime, timedelta
from typing import Any, Dict, List, Optional, Tuple


class CarbonRecommender:
    """Selects lowest-carbon contiguous operating windows from real forecast data."""

    DEVICE_PROFILES: Dict[str, Dict[str, Any]] = {
        "EV_CHARGER": {"duration_hours": 4, "priority": "high"},
        "AIR_CONDITIONER": {"duration_hours": 3, "priority": "medium"},
        "WASHING_MACHINE": {"duration_hours": 2, "priority": "low"},
        "WATER_HEATER": {"duration_hours": 1, "priority": "medium"},
        "SMART_PLUG": {"duration_hours": 1, "priority": "low"},
    }

    DEFAULT_APPLIANCE_DURATION = 2  # Representative household appliance cycle (hours)
    EV_CHARGER_DURATION = 4
    BASELINE_METHOD = "window_average"

    @staticmethod
    def _parse_valid_points(prediction: Any) -> List[Tuple[datetime, float]]:
        """Extract chronologically sorted (timestamp, predictedIntensity) pairs."""
        if not isinstance(prediction, dict):
            return []

        raw_points = prediction.get("data_points")
        if raw_points is None:
            raw_points = prediction.get("dataPoints")
        if not isinstance(raw_points, list) or len(raw_points) == 0:
            return []

        valid: List[Tuple[datetime, float]] = []
        for dp in raw_points:
            if not isinstance(dp, dict):
                continue
            raw_time = dp.get("time")
            raw_val = dp.get("predictedIntensity")
            if raw_time is None or raw_val is None or isinstance(raw_val, bool):
                continue
            try:
                dt = datetime.fromisoformat(str(raw_time))
                val = float(raw_val)
            except (TypeError, ValueError):
                continue
            if not math.isfinite(val) or val < 0.0:
                continue
            valid.append((dt, val))

        valid.sort(key=lambda item: item[0])
        # Deduplicate identical timestamps (keep first valid entry)
        deduped: List[Tuple[datetime, float]] = []
        for dt, val in valid:
            if deduped and deduped[-1][0] == dt:
                continue
            deduped.append((dt, val))
        return deduped

    @staticmethod
    def _format_window(start_dt: datetime, end_dt: datetime) -> str:
        return f"{start_dt.strftime('%H:%M')} - {end_dt.strftime('%H:%M')}"

    @classmethod
    def _compute_savings(
        cls, selected_intensity: float, baseline_intensity: float
    ) -> Tuple[float, Optional[float]]:
        """Compare selected intensity against baseline intensity (gCO2eq/kWh)."""
        saving_gco2 = baseline_intensity - selected_intensity
        if baseline_intensity <= 0.0:
            return round(saving_gco2, 2), None
        saving_pct = (saving_gco2 / baseline_intensity) * 100.0
        return round(saving_gco2, 2), round(saving_pct, 2)

    @classmethod
    def _find_best_window(
        cls,
        points: List[Tuple[datetime, float]],
        duration_hours: int,
        baseline_intensity: float,
    ) -> Optional[Dict[str, Any]]:
        """Find the contiguous duration_hours block with the lowest mean intensity."""
        if duration_hours < 1 or len(points) < duration_hours:
            return None

        best_slice: Optional[List[Tuple[datetime, float]]] = None
        best_mean: Optional[float] = None

        for i in range(len(points) - duration_hours + 1):
            window = points[i : i + duration_hours]
            # Require strictly consecutive 1-hour steps
            is_contiguous = all(
                (window[k][0] - window[k - 1][0]) == timedelta(hours=1)
                for k in range(1, len(window))
            )
            if not is_contiguous:
                continue

            mean_intensity = sum(val for _, val in window) / duration_hours
            if best_mean is None or mean_intensity < best_mean:
                best_mean = mean_intensity
                best_slice = window

        if best_slice is None or best_mean is None:
            return None

        start_dt = best_slice[0][0]
        end_dt = best_slice[-1][0] + timedelta(hours=1)
        saving_gco2, saving_pct = cls._compute_savings(best_mean, baseline_intensity)

        return {
            "window": cls._format_window(start_dt, end_dt),
            "startTime": start_dt.isoformat(),
            "endTime": end_dt.isoformat(),
            "durationHours": duration_hours,
            "averageIntensity": round(best_mean, 2),
            "baselineIntensity": round(baseline_intensity, 2),
            "baselineMethod": cls.BASELINE_METHOD,
            "savingGco2eqPerKwh": saving_gco2,
            "estimatedCarbonSavingPercent": saving_pct,
        }

    def get_recommendation(self, prediction: Any) -> Dict[str, Any]:
        """Recommend best single hour, EV charging window, and appliance window."""
        points = self._parse_valid_points(prediction)
        if not points:
            unavailable_text = (
                "Valid forecast data is unavailable. Cannot calculate optimal "
                "operating windows or carbon savings."
            )
            return {
                "status": "unavailable",
                "best_charging_time": "Not available",
                "best_appliance_time": "Not available",
                "bestChargingTime": "Not available",
                "bestApplianceTime": "Not available",
                "best_hour": None,
                "bestHour": None,
                "ev_charger": None,
                "evCharger": None,
                "appliance": None,
                "applianceWindow": None,
                "baseline": None,
                "estimated_carbon_saving_percent": None,
                "estimatedCarbonSavingPercent": None,
                "estimated_carbon_saving_gco2eq_kwh": None,
                "estimatedCarbonSavingGco2eqPerKwh": None,
                "planning_window_hours": 0,
                "planningWindowHours": 0,
                "text": unavailable_text,
                "summary": unavailable_text,
            }

        baseline_intensity = sum(val for _, val in points) / len(points)
        best_hour = self._find_best_window(points, 1, baseline_intensity)
        ev_window = self._find_best_window(
            points, self.EV_CHARGER_DURATION, baseline_intensity
        )
        appliance_window = self._find_best_window(
            points, self.DEFAULT_APPLIANCE_DURATION, baseline_intensity
        )

        # Build concise summary strictly from real calculated numbers
        def _fmt_delta(pct: Optional[float], gco2: float) -> str:
            if pct is None:
                return "no percentage change (zero baseline)"
            if pct > 0:
                return f"{pct:.2f}% lower ({gco2:.2f} gCO2eq/kWh saved)"
            if pct < 0:
                return f"{abs(pct):.2f}% higher ({abs(gco2):.2f} gCO2eq/kWh above baseline)"
            return "0.00% difference"

        if ev_window is not None:
            saving_text = _fmt_delta(
                ev_window["estimatedCarbonSavingPercent"],
                ev_window["savingGco2eqPerKwh"],
            )
            summary = (
                f"Best {self.EV_CHARGER_DURATION}h EV charging window: "
                f"{ev_window['window']} (avg {ev_window['averageIntensity']:.2f} vs. "
                f"{ev_window['baselineIntensity']:.2f} gCO2eq/kWh window average; "
                f"{saving_text})."
            )
        elif best_hour is not None:
            saving_text = _fmt_delta(
                best_hour["estimatedCarbonSavingPercent"],
                best_hour["savingGco2eqPerKwh"],
            )
            summary = (
                f"Lowest-intensity hour in forecast: {best_hour['window']} "
                f"({best_hour['averageIntensity']:.2f} vs. "
                f"{best_hour['baselineIntensity']:.2f} gCO2eq/kWh window average; "
                f"{saving_text}). Forecast too short for a {self.EV_CHARGER_DURATION}h EV block."
            )
        else:
            summary = "Valid forecast data is insufficient to determine a schedule."

        primary = ev_window or appliance_window or best_hour
        best_charging_str = ev_window["window"] if ev_window else "Not available"
        best_appliance_str = (
            appliance_window["window"] if appliance_window else "Not available"
        )
        baseline_info = {
            "method": self.BASELINE_METHOD,
            "intensity": round(baseline_intensity, 2),
            "unit": "gCO2eq/kWh",
            "hoursConsidered": len(points),
        }
        saving_pct = primary["estimatedCarbonSavingPercent"] if primary else None
        saving_gco2 = primary["savingGco2eqPerKwh"] if primary else None

        return {
            "status": "ok",
            # Legacy snake_case keys (preserved for existing Python consumers/tests)
            "best_charging_time": best_charging_str,
            "best_appliance_time": best_appliance_str,
            "best_hour": best_hour,
            "ev_charger": ev_window,
            "appliance": appliance_window,
            "baseline": baseline_info,
            "estimated_carbon_saving_percent": saving_pct,
            "estimated_carbon_saving_gco2eq_kwh": saving_gco2,
            "planning_window_hours": len(points),
            "text": summary,
            # Canonical camelCase keys aligned with Spring Boot DTOs
            "bestChargingTime": best_charging_str,
            "bestApplianceTime": best_appliance_str,
            "bestHour": best_hour,
            "evCharger": ev_window,
            "applianceWindow": appliance_window,
            "estimatedCarbonSavingPercent": saving_pct,
            "estimatedCarbonSavingGco2eqPerKwh": saving_gco2,
            "planningWindowHours": len(points),
            "summary": summary,
        }

    def get_recommendation_for_device(
        self,
        device_type: str,
        prediction: Optional[Dict[str, Any]] = None,
    ) -> Dict[str, Any]:
        """Recommend an optimal window for a specific device from forecast data."""
        normalized_device = str(device_type or "general").strip().upper()
        profile = self.DEVICE_PROFILES.get(normalized_device)
        if profile is None:
            duration_hours = 1
            priority = "low"
            used_default_profile = True
        else:
            duration_hours = int(profile["duration_hours"])
            priority = str(profile["priority"])
            used_default_profile = False

        points = self._parse_valid_points(prediction)
        if not points:
            return {
                "status": "unavailable",
                "deviceType": device_type,
                "durationHours": duration_hours,
                "priority": priority,
                "usedDefaultProfile": used_default_profile,
                "idealWindow": None,
                "nextAvailable": None,
                "startTime": None,
                "endTime": None,
                "averageIntensity": None,
                "baselineIntensity": None,
                "baselineMethod": self.BASELINE_METHOD,
                "savingGco2eqPerKwh": None,
                "estimatedCarbonSavingPercent": None,
                "estimatedCarbonSaving": None,
                "planningWindowHours": 0,
                "message": (
                    "Valid forecast data is unavailable. Supply forecast data or "
                    "ensure the Random Forest model and historical dataset are available."
                ),
            }

        baseline_intensity = sum(val for _, val in points) / len(points)
        window = self._find_best_window(points, duration_hours, baseline_intensity)
        if window is None:
            return {
                "status": "unavailable",
                "deviceType": device_type,
                "durationHours": duration_hours,
                "priority": priority,
                "usedDefaultProfile": used_default_profile,
                "idealWindow": None,
                "nextAvailable": None,
                "startTime": None,
                "endTime": None,
                "averageIntensity": None,
                "baselineIntensity": round(baseline_intensity, 2),
                "baselineMethod": self.BASELINE_METHOD,
                "savingGco2eqPerKwh": None,
                "estimatedCarbonSavingPercent": None,
                "estimatedCarbonSaving": None,
                "planningWindowHours": len(points),
                "message": (
                    f"Forecast does not contain {duration_hours} contiguous hourly "
                    f"predictions required for {device_type}."
                ),
            }

        saving_pct = window["estimatedCarbonSavingPercent"]
        saving_gco2 = window["savingGco2eqPerKwh"]
        if saving_pct is None:
            saving_label = "Not available (zero baseline intensity)"
        elif saving_pct > 0:
            saving_label = (
                f"{saving_pct:.2f}% reduction ({saving_gco2:.2f} gCO2eq/kWh "
                f"vs. {self.BASELINE_METHOD})"
            )
        elif saving_pct < 0:
            saving_label = (
                f"{abs(saving_pct):.2f}% higher ({abs(saving_gco2):.2f} gCO2eq/kWh "
                f"above {self.BASELINE_METHOD})"
            )
        else:
            saving_label = f"0.00% difference (0.00 gCO2eq/kWh vs. {self.BASELINE_METHOD})"

        return {
            "status": "ok",
            "deviceType": device_type,
            "durationHours": duration_hours,
            "priority": priority,
            "usedDefaultProfile": used_default_profile,
            "idealWindow": window["window"],
            "nextAvailable": window["startTime"],
            "startTime": window["startTime"],
            "endTime": window["endTime"],
            "averageIntensity": window["averageIntensity"],
            "baselineIntensity": window["baselineIntensity"],
            "baselineMethod": window["baselineMethod"],
            "savingGco2eqPerKwh": saving_gco2,
            "estimatedCarbonSavingPercent": saving_pct,
            "estimatedCarbonSaving": saving_label,
            "planningWindowHours": len(points),
            "message": (
                f"Lowest-intensity {duration_hours}h window in the {len(points)}h "
                f"forecast is {window['window']}."
            ),
        }
