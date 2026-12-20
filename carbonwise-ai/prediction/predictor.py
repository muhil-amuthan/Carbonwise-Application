"""Carbon Intensity Predictor - Real Random Forest Inference"""
import math
import os
import threading
from datetime import datetime, timedelta
from typing import Any, Dict, List, Optional, Tuple

import joblib
import numpy as np
import pandas as pd

from preprocessing.data_cleaner import DataCleaner

EXPECTED_FEATURES: List[str] = [
    "hour",
    "day_of_week",
    "month",
    "is_weekend",
    "temperature",
    "humidity",
    "intensity",
    "intensity_lag_1",
    "intensity_lag_6",
    "intensity_lag_24",
    "intensity_rolling_6h",
]

MIN_HISTORY_HOURS = 25  # Covers t-24 .. t inclusive for lag_24 and rolling_6h (t-6..t-1)
PROMOTED_DIRECT_HORIZONS: Tuple[int, ...] = (6, 12, 24)  # Verified to beat recursive RF MAE in backtesting
BLEND_24H_DIRECT_WEIGHT: float = 0.5
BLEND_24H_PERSISTENCE_WEIGHT: float = 0.5


class ModelUnavailableError(RuntimeError):
    """Raised when the trained model artifact cannot be loaded or is invalid."""


class CarbonPredictor:
    def __init__(
        self,
        model_path: Optional[str] = None,
        dataset_path: Optional[str] = None,
        direct_model_dir: Optional[str] = None,
        direct_horizons: Tuple[int, ...] = PROMOTED_DIRECT_HORIZONS,
    ):
        base_dir = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
        self.model_dir = direct_model_dir or os.path.join(base_dir, "saved_models")
        self.model_path = model_path or os.path.join(
            self.model_dir, "random_forest_carbon.pkl"
        )
        self.dataset_path = dataset_path or os.path.join(
            base_dir, "datasets", "carbon_intensity_hourly.csv"
        )
        self.direct_horizons = tuple(sorted({int(h) for h in direct_horizons}))
        self.model = None
        self.features: List[str] = []
        self.load_error: Optional[str] = None
        self.direct_models: Dict[int, Any] = {}
        self.direct_model_paths: Dict[int, str] = {}
        self.direct_load_errors: Dict[int, str] = {}
        self._context_cache_lock = threading.Lock()
        self._context_cache_key: Optional[Tuple[int, int]] = None
        self._context_cache_value: Optional[Dict[str, Any]] = None
        self._context_cache_hits: int = 0
        self._context_cache_misses: int = 0
        self._load_models()

    def _load_models(self) -> None:
        """Load and validate the saved joblib artifact containing model and features."""
        self.model = None
        self.features = []
        self.load_error = None

        if not os.path.exists(self.model_path):
            self.load_error = f"Model artifact not found: {self.model_path}"
            return

        try:
            artifact = joblib.load(self.model_path)
        except Exception as exc:
            self.load_error = f"Failed to load model artifact: {exc}"
            return

        if not isinstance(artifact, dict):
            self.load_error = (
                f"Invalid model artifact format: expected dict, got {type(artifact).__name__}"
            )
            return

        if "model" not in artifact or "features" not in artifact:
            self.load_error = (
                "Invalid model artifact: must contain both 'model' and 'features' keys"
            )
            return

        model = artifact["model"]
        features = list(artifact["features"])

        if not callable(getattr(model, "predict", None)):
            self.load_error = "Invalid model artifact: 'model' does not expose predict()"
            return

        if features != EXPECTED_FEATURES:
            self.load_error = (
                f"Feature mismatch in model artifact. Expected {EXPECTED_FEATURES}, "
                f"got {features}"
            )
            return

        n_features_in = getattr(model, "n_features_in_", None)
        if n_features_in is not None and n_features_in != len(features):
            self.load_error = (
                f"Model expects {n_features_in} features but artifact lists {len(features)}"
            )
            return

        self.model = model
        self.features = features
        self._load_direct_models()

    def _load_direct_models(self) -> None:
        """Load validated direct horizon artifacts (never overwrites recursive model)."""
        self.direct_models = {}
        self.direct_model_paths = {}
        self.direct_load_errors = {}

        for h in self.direct_horizons:
            path = os.path.join(self.model_dir, f"random_forest_carbon_{h}h.pkl")
            if not os.path.exists(path):
                self.direct_load_errors[h] = f"Direct model not found: {path}"
                continue
            try:
                artifact = joblib.load(path)
            except Exception as exc:
                self.direct_load_errors[h] = f"Failed to load direct {h}h model: {exc}"
                continue
            if not isinstance(artifact, dict) or "model" not in artifact or "features" not in artifact:
                self.direct_load_errors[h] = f"Invalid direct {h}h artifact keys."
                continue
            model = artifact["model"]
            features = list(artifact["features"])
            if not callable(getattr(model, "predict", None)):
                self.direct_load_errors[h] = f"Direct {h}h model missing predict()."
                continue
            if features != EXPECTED_FEATURES:
                self.direct_load_errors[h] = (
                    f"Direct {h}h feature mismatch. Expected {EXPECTED_FEATURES}, got {features}"
                )
                continue
            if artifact.get("horizon_hours") != h or artifact.get("model_strategy") != "direct":
                self.direct_load_errors[h] = (
                    f"Direct {h}h metadata mismatch: horizon_hours={artifact.get('horizon_hours')}, "
                    f"model_strategy={artifact.get('model_strategy')}"
                )
                continue
            n_features_in = getattr(model, "n_features_in_", None)
            if n_features_in is not None and n_features_in != len(features):
                self.direct_load_errors[h] = (
                    f"Direct {h}h model expects {n_features_in} features, artifact lists {len(features)}"
                )
                continue
            self.direct_models[h] = model
            self.direct_model_paths[h] = path

    @property
    def is_ready(self) -> bool:
        return self.model is not None and self.features == EXPECTED_FEATURES

    def _ensure_model_ready(self) -> None:
        if not self.is_ready:
            raise ModelUnavailableError(
                self.load_error or "Trained Random Forest model is not loaded."
            )

    @staticmethod
    def _validate_finite_number(value: Any, name: str) -> float:
        if isinstance(value, bool):
            raise ValueError(f"Invalid boolean value for '{name}'.")
        try:
            num = float(value)
        except (TypeError, ValueError) as exc:
            raise ValueError(f"'{name}' must be a numeric value.") from exc
        if not math.isfinite(num):
            raise ValueError(f"'{name}' must be a finite numeric value.")
        return num

    @staticmethod
    def _clone_context(ctx: Dict[str, Any]) -> Dict[str, Any]:
        """Return an isolated copy so callers can never mutate cached context state."""
        cloned = dict(ctx)
        cloned["intensity_history"] = list(ctx["intensity_history"])
        return cloned

    def _load_latest_dataset_context(self) -> Dict[str, Any]:
        """Load the latest contiguous 25-hour window with thread-safe (mtime_ns, size) caching."""
        with self._context_cache_lock:
            try:
                stat = os.stat(self.dataset_path)
            except FileNotFoundError:
                self._context_cache_key = None
                self._context_cache_value = None
                raise FileNotFoundError(
                    f"Historical dataset not found for seeding predictions: {self.dataset_path}"
                )

            cache_key = (stat.st_mtime_ns, stat.st_size)
            if (
                self._context_cache_key == cache_key
                and self._context_cache_value is not None
            ):
                self._context_cache_hits += 1
                return self._clone_context(self._context_cache_value)

            self._context_cache_misses += 1
            raw = pd.read_csv(self.dataset_path)
            required_cols = {"timestamp", "intensity", "temperature", "humidity"}
            missing_cols = required_cols - set(raw.columns)
            if missing_cols:
                self._context_cache_key = None
                self._context_cache_value = None
                raise ValueError(
                    f"Dataset is missing required columns: {sorted(missing_cols)}"
                )

            cleaner = DataCleaner()
            df = cleaner.clean_carbon_data(raw)
            if len(df) < MIN_HISTORY_HOURS:
                self._context_cache_key = None
                self._context_cache_value = None
                raise ValueError(
                    f"Dataset has fewer than {MIN_HISTORY_HOURS} hourly rows after reindexing."
                )

            # Find the newest timestamp t with valid temperature, humidity, and 25 contiguous
            # hourly intensity readings [t-24 .. t].
            intensities = df["intensity"].to_numpy(dtype=float)
            temps = df["temperature"].to_numpy(dtype=float)
            hums = df["humidity"].to_numpy(dtype=float)
            timestamps = df["timestamp"].tolist()

            for idx in range(len(df) - 1, MIN_HISTORY_HOURS - 2, -1):
                window = intensities[idx - MIN_HISTORY_HOURS + 1 : idx + 1]
                if (
                    np.all(np.isfinite(window))
                    and math.isfinite(temps[idx])
                    and math.isfinite(hums[idx])
                ):
                    grid_scope = None
                    if "grid_scope" in df.columns and pd.notna(df["grid_scope"].iloc[idx]):
                        grid_scope = str(df["grid_scope"].iloc[idx])
                    ctx = {
                        "timestamp": pd.Timestamp(timestamps[idx]).to_pydatetime(),
                        "temperature": float(temps[idx]),
                        "humidity": float(hums[idx]),
                        "intensity_history": [float(v) for v in window],
                        "data_source": "historical_dataset",
                        "is_live": False,
                        "grid_scope": grid_scope,
                    }
                    self._context_cache_key = cache_key
                    self._context_cache_value = ctx
                    return self._clone_context(ctx)

            self._context_cache_key = None
            self._context_cache_value = None
            raise ValueError(
                f"No contiguous {MIN_HISTORY_HOURS}-hour window with valid intensity, "
                "temperature, and humidity found in dataset."
            )

    def _validate_context(self, context: Dict[str, Any], hours: int) -> Dict[str, Any]:
        if not isinstance(context, dict):
            raise ValueError("Prediction context must be a JSON object/dict.")

        for field in ("timestamp", "temperature", "humidity", "intensity_history"):
            if field not in context or context[field] is None:
                raise ValueError(f"Missing required context field: '{field}'.")

        try:
            origin_ts = pd.Timestamp(context["timestamp"]).to_pydatetime()
        except Exception as exc:
            raise ValueError(f"Invalid 'timestamp': {context['timestamp']}") from exc
        if pd.isna(origin_ts):
            raise ValueError("Invalid 'timestamp': cannot be NaT/empty.")

        temperature = self._validate_finite_number(context["temperature"], "temperature")
        humidity = self._validate_finite_number(context["humidity"], "humidity")
        if not (0.0 <= humidity <= 100.0):
            raise ValueError("'humidity' must be between 0 and 100.")

        raw_history = context["intensity_history"]
        if not isinstance(raw_history, (list, tuple, np.ndarray)):
            raise ValueError(
                "'intensity_history' must be a list of hourly intensity values ending at timestamp."
            )
        if len(raw_history) < MIN_HISTORY_HOURS:
            raise ValueError(
                f"'intensity_history' requires at least {MIN_HISTORY_HOURS} consecutive hourly values "
                f"(received {len(raw_history)})."
            )
        history = [
            self._validate_finite_number(v, f"intensity_history[{i}]")
            for i, v in enumerate(raw_history)
        ]

        weather_forecast: Optional[List[Tuple[float, float]]] = None
        if context.get("weather_forecast") is not None:
            wf = context["weather_forecast"]
            if not isinstance(wf, list) or len(wf) < hours - 1:
                raise ValueError(
                    f"'weather_forecast' must provide at least {max(hours - 1, 0)} entries "
                    "for recursive future steps (one per step after origin t)."
                )
            weather_forecast = []
            for idx, entry in enumerate(wf[: max(hours - 1, 0)]):
                if not isinstance(entry, dict) or "temperature" not in entry or "humidity" not in entry:
                    raise ValueError(
                        f"weather_forecast[{idx}] must include 'temperature' and 'humidity'."
                    )
                ft = self._validate_finite_number(entry["temperature"], f"weather_forecast[{idx}].temperature")
                fh = self._validate_finite_number(entry["humidity"], f"weather_forecast[{idx}].humidity")
                if not (0.0 <= fh <= 100.0):
                    raise ValueError(f"weather_forecast[{idx}].humidity must be between 0 and 100.")
                weather_forecast.append((ft, fh))

        is_live = bool(context.get("is_live", False))
        data_source = str(context.get("data_source", "caller_provided"))

        return {
            "timestamp": origin_ts,
            "temperature": temperature,
            "humidity": humidity,
            "intensity_history": history,
            "weather_forecast": weather_forecast,
            "data_source": data_source,
            "is_live": is_live,
            "grid_scope": context.get("grid_scope"),
        }

    def _build_feature_row(
        self,
        origin_ts: datetime,
        temperature: float,
        humidity: float,
        history: List[float],
    ) -> pd.DataFrame:
        """Build a single-row DataFrame using the exact 11 training features in exact order."""
        if len(history) < MIN_HISTORY_HOURS:
            raise ValueError(
                f"Need at least {MIN_HISTORY_HOURS} consecutive hourly readings, got {len(history)}."
            )

        day_of_week = origin_ts.weekday()  # Monday=0 .. Sunday=6 (matches pandas dt.dayofweek)
        values = {
            "hour": origin_ts.hour,
            "day_of_week": day_of_week,
            "month": origin_ts.month,
            "is_weekend": int(day_of_week >= 5),
            "temperature": float(temperature),
            "humidity": float(humidity),
            "intensity": float(history[-1]),
            "intensity_lag_1": float(history[-2]),
            "intensity_lag_6": float(history[-7]),
            "intensity_lag_24": float(history[-25]),
            "intensity_rolling_6h": float(np.mean(history[-7:-1])),  # strictly t-6 .. t-1
        }

        row = pd.DataFrame([[values[col] for col in self.features]], columns=self.features)
        if list(row.columns) != EXPECTED_FEATURES:
            raise ValueError("Constructed feature order does not match training schema.")
        if not np.all(np.isfinite(row.to_numpy(dtype=float))):
            raise ValueError("Feature row contains NaN or non-finite values.")
        return row

    def _predict_with_uncertainty(
        self, X_row: pd.DataFrame, model: Any = None
    ) -> Tuple[float, Optional[float]]:
        active_model = self.model if model is None else model
        pred = float(active_model.predict(X_row)[0])
        if not math.isfinite(pred):
            raise ValueError("Model returned a non-finite prediction.")

        pred_std: Optional[float] = None
        estimators = getattr(active_model, "estimators_", None)
        if estimators:
            x_np = X_row.to_numpy(dtype=float)
            tree_preds = np.array([float(est.predict(x_np)[0]) for est in estimators])
            pred_std = float(np.std(tree_preds))
        return pred, pred_std

    @staticmethod
    def _blend_24h_prediction(direct_pred: Any, current_intensity: Any) -> float:
        """Compute fixed 50/50 24h blend: 0.5 * direct_24h_prediction + 0.5 * current_intensity."""
        direct_val = CarbonPredictor._validate_finite_number(direct_pred, "direct_24h_prediction")
        curr_val = CarbonPredictor._validate_finite_number(current_intensity, "current_intensity")
        return (BLEND_24H_DIRECT_WEIGHT * direct_val) + (BLEND_24H_PERSISTENCE_WEIGHT * curr_val)

    def predict(
        self,
        hours: int,
        context: Optional[Dict[str, Any]] = None,
        use_direct: bool = True,
    ) -> Dict[str, Any]:
        """Generate next-hour or multi-hour RF forecasts.

        When use_direct=True and verified direct artifacts are loaded:
        - 6h and 12h use their direct horizon models from origin-time features.
        - 24h uses the validated fixed 50/50 blend:
          0.5 * direct_24h_prediction + 0.5 * current_intensity (strategy:
          'direct_persistence_blend').
        - All other horizons (and missing-artifact fallbacks) use the recursive
          1-step model on a pure recursive trajectory so direct/blended outputs
          never alter recursive lags.
        """
        self._ensure_model_ready()

        if isinstance(hours, bool) or not isinstance(hours, int) or hours < 1 or hours > 72:
            raise ValueError("'hours' must be an integer between 1 and 72.")

        if context is None:
            ctx = self._load_latest_dataset_context()
            ctx["weather_forecast"] = None
        else:
            ctx = self._validate_context(context, hours)

        history = list(ctx["intensity_history"])
        origin_ts = ctx["timestamp"]
        current_ts = origin_ts
        last_temp = ctx["temperature"]
        last_hum = ctx["humidity"]
        weather_forecast = ctx.get("weather_forecast")

        # Origin-time feature row used strictly for direct multi-horizon models
        X_origin = self._build_feature_row(origin_ts, last_temp, last_hum, history)
        origin_intensity = float(X_origin["intensity"].iloc[0])

        data_points: List[Dict[str, Any]] = []
        direct_horizons_used: List[int] = []
        weather_assumed_constant = False

        for step in range(1, hours + 1):
            if step == 1:
                step_temp, step_hum = last_temp, last_hum
                rec_weather_source = "observed_at_origin"
            elif weather_forecast is not None:
                step_temp, step_hum = weather_forecast[step - 2]
                rec_weather_source = "provided_forecast"
            else:
                step_temp, step_hum = last_temp, last_hum
                rec_weather_source = "persisted_last_observed"

            # Advance the pure recursive trajectory independently
            X_row = self._build_feature_row(current_ts, step_temp, step_hum, history)
            rec_pred, rec_std = self._predict_with_uncertainty(X_row, self.model)
            history.append(rec_pred)

            future_time = current_ts + timedelta(hours=1)
            blend_metadata: Optional[Dict[str, Any]] = None
            if use_direct and step in self.direct_models:
                direct_pred, direct_std = self._predict_with_uncertainty(
                    X_origin, self.direct_models[step]
                )
                is_recursive = False
                weather_source = "observed_at_origin"
                artifact_name = os.path.basename(self.direct_model_paths[step])
                direct_horizons_used.append(step)

                if step == 24:
                    persistence_pred = self._validate_finite_number(
                        origin_intensity, "current_intensity"
                    )
                    predicted = self._blend_24h_prediction(direct_pred, persistence_pred)
                    # Std(0.5 * X + 0.5 * c) = 0.5 * Std(X) for constant persistence c
                    pred_std = (
                        BLEND_24H_DIRECT_WEIGHT * direct_std
                        if direct_std is not None
                        else None
                    )
                    strategy = "direct_persistence_blend"
                    blend_metadata = {
                        "blendWeights": {
                            "direct": BLEND_24H_DIRECT_WEIGHT,
                            "persistence": BLEND_24H_PERSISTENCE_WEIGHT,
                        },
                        "directModelPrediction": round(direct_pred, 2),
                        "persistencePrediction": round(persistence_pred, 2),
                        "blendedPrediction": round(predicted, 2),
                    }
                else:
                    predicted, pred_std = direct_pred, direct_std
                    strategy = "direct"
            else:
                predicted, pred_std = rec_pred, rec_std
                strategy = "recursive"
                is_recursive = step > 1
                weather_source = rec_weather_source
                artifact_name = os.path.basename(self.model_path)
                if rec_weather_source == "persisted_last_observed":
                    weather_assumed_constant = True

            point: Dict[str, Any] = {
                "time": future_time.isoformat(),
                "predictedIntensity": round(predicted, 2),
                "horizonHours": step,
                "isRecursive": is_recursive,
                "forecastStrategy": strategy,
                "modelArtifact": artifact_name,
                "weatherSource": weather_source,
            }
            if blend_metadata is not None:
                point.update(blend_metadata)
            if pred_std is not None:
                point["predictionStd"] = round(pred_std, 2)
            data_points.append(point)
            current_ts = future_time

        return {
            "timestamp": datetime.now().isoformat(),
            "referenceTimestamp": origin_ts.isoformat(),
            "dataSource": ctx["data_source"],
            "isLive": ctx["is_live"],
            "gridScope": ctx.get("grid_scope"),
            "weatherAssumedConstant": weather_assumed_constant,
            "modelType": type(self.model).__name__,
            "features": list(self.features),
            "directHorizonsUsed": direct_horizons_used,
            "data_points": data_points,
        }

    def get_live_intensity(self) -> Dict[str, Any]:
        """Return honest unavailable status since no live grid telemetry feed is configured."""
        response: Dict[str, Any] = {
            "status": "unavailable",
            "isLive": False,
            "message": (
                "No real-time grid carbon intensity feed is configured. "
                "Use GET /api/prediction/<1|6|12|24>h for Random Forest forecasts "
                "seeded from historical data, or POST live context to the prediction endpoint."
            ),
            "timestamp": datetime.now().isoformat(),
        }
        try:
            ctx = self._load_latest_dataset_context()
            response["latestHistoricalRecord"] = {
                "timestamp": ctx["timestamp"].isoformat(),
                "intensity": round(ctx["intensity_history"][-1], 2),
                "temperature": ctx["temperature"],
                "humidity": ctx["humidity"],
                "gridScope": ctx.get("grid_scope"),
                "isLive": False,
            }
        except Exception as exc:
            response["latestHistoricalRecordError"] = str(exc)
        return response

    def spatial_interpolation(
        self, sensor_data: List[Dict[str, Any]], grid_resolution: int = 12
    ) -> Dict[str, Any]:
        """Deterministic Inverse Distance Weighting (IDW) over valid real sensor points."""
        if not isinstance(grid_resolution, int) or isinstance(grid_resolution, bool) or grid_resolution < 1 or grid_resolution > 50:
            raise ValueError("'grid_resolution' must be an integer between 1 and 50.")

        if not isinstance(sensor_data, list) or len(sensor_data) == 0:
            return {
                "status": "unavailable",
                "error": "No sensor readings provided for spatial interpolation.",
                "gridResolution": grid_resolution,
                "totalCells": 0,
                "hotspots": 0,
                "greenZones": 0,
                "grid": [],
            }

        valid_points: List[Tuple[float, float, float]] = []
        for idx, pt in enumerate(sensor_data):
            if not isinstance(pt, dict):
                continue
            lat = pt.get("latitude")
            lng = pt.get("longitude")
            val = pt.get("intensity")
            if lat is None or lng is None or val is None:
                continue
            lat_f = self._validate_finite_number(lat, f"sensor_data[{idx}].latitude")
            lng_f = self._validate_finite_number(lng, f"sensor_data[{idx}].longitude")
            val_f = self._validate_finite_number(val, f"sensor_data[{idx}].intensity")
            valid_points.append((lat_f, lng_f, val_f))

        if not valid_points:
            return {
                "status": "unavailable",
                "error": (
                    "No valid sensor points found. Each reading must include numeric "
                    "'latitude', 'longitude', and 'intensity'."
                ),
                "gridResolution": grid_resolution,
                "totalCells": 0,
                "hotspots": 0,
                "greenZones": 0,
                "grid": [],
            }

        lats = [p[0] for p in valid_points]
        lngs = [p[1] for p in valid_points]
        min_lat, max_lat = min(lats), max(lats)
        min_lng, max_lng = min(lngs), max(lngs)
        if min_lat == max_lat:
            min_lat -= 0.01
            max_lat += 0.01
        if min_lng == max_lng:
            min_lng -= 0.01
            max_lng += 0.01

        grid = []
        for row in range(grid_resolution):
            lat = min_lat + (row / max(grid_resolution - 1, 1)) * (max_lat - min_lat)
            for col in range(grid_resolution):
                lng = min_lng + (col / max(grid_resolution - 1, 1)) * (max_lng - min_lng)
                exact = None
                num = 0.0
                den = 0.0
                for p_lat, p_lng, p_val in valid_points:
                    dist_sq = (lat - p_lat) ** 2 + (lng - p_lng) ** 2
                    if dist_sq == 0.0:
                        exact = p_val
                        break
                    weight = 1.0 / dist_sq
                    num += weight * p_val
                    den += weight
                intensity = exact if exact is not None else (num / den)
                grid.append(
                    {
                        "row": row,
                        "col": col,
                        "latitude": round(lat, 4),
                        "longitude": round(lng, 4),
                        "interpolatedIntensity": round(float(intensity), 2),
                        "isHotspot": intensity > 400,
                        "isGreenZone": intensity < 150,
                    }
                )

        return {
            "status": "ok",
            "method": "idw",
            "sourcePointCount": len(valid_points),
            "gridResolution": grid_resolution,
            "totalCells": len(grid),
            "hotspots": sum(1 for c in grid if c["isHotspot"]),
            "greenZones": sum(1 for c in grid if c["isGreenZone"]),
            "grid": grid,
        }
