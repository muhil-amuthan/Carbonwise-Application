"""CarbonWise AI Prediction Server"""
import logging
import os
import re
from typing import List, Union

from flask import Flask, jsonify, request
from flask_cors import CORS
from werkzeug.exceptions import HTTPException

from prediction.predictor import CarbonPredictor, ModelUnavailableError
from recommendation.recommender import CarbonRecommender

logger = logging.getLogger("carbonwise_ai.api")
if not logger.handlers:
    logging.basicConfig(
        level=os.getenv("LOG_LEVEL", "INFO"),
        format="%(asctime)s %(levelname)s %(name)s: %(message)s",
    )

# Explicit CORS origins matching existing repo configuration only:
# - carbonwise-backend/src/main/java/com/carbonwise/config/CorsConfig.java
# - frontend/ (https://carbonwise-application.onrender.com)
# No invented production domains and no wildcard "*".
DEFAULT_ALLOWED_ORIGINS: List[Union[str, re.Pattern]] = [
    re.compile(r"^http://localhost(:\d+)?$"),
    re.compile(r"^http://127\.0\.0\.1(:\d+)?$"),
    "https://carbonwise-application.onrender.com",
    "https://carbonwise.in",
    re.compile(r"^https://[a-zA-Z0-9-]+\.carbonwise\.in$"),
    re.compile(r"^https://[a-zA-Z0-9-]+\.app\.github\.dev$"),
]


def _parse_positive_int_env(name: str, default: int, *, min_value: int = 1, max_value: int = None) -> int:
    raw = os.getenv(name, "").strip()
    if not raw:
        return default
    try:
        value = int(raw)
    except ValueError:
        logger.warning("Invalid integer for %s=%r; using default %d", name, raw, default)
        return default
    if value < min_value or (max_value is not None and value > max_value):
        logger.warning(
            "Out-of-range value for %s=%d (expected >= %d%s); using default %d",
            name,
            value,
            min_value,
            f" and <= {max_value}" if max_value is not None else "",
            default,
        )
        return default
    return value


def _load_allowed_origins() -> List[Union[str, re.Pattern]]:
    raw = os.getenv("ALLOWED_ORIGINS", "").strip()
    if not raw:
        return list(DEFAULT_ALLOWED_ORIGINS)
    origins: List[Union[str, re.Pattern]] = []
    for item in raw.split(","):
        token = item.strip()
        if not token or token == "*":
            continue
        if token.startswith("^"):
            try:
                origins.append(re.compile(token))
            except re.error as exc:
                logger.warning("Ignoring invalid regex in ALLOWED_ORIGINS (%r): %s", token, exc)
        else:
            origins.append(token)
    return origins


app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = _parse_positive_int_env(
    "MAX_CONTENT_LENGTH_BYTES", 1 * 1024 * 1024, min_value=1024
)
CORS(
    app,
    origins=_load_allowed_origins(),
    methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Authorization", "Content-Type", "Accept", "Origin"],
)

predictor = CarbonPredictor()
recommender = CarbonRecommender()

VALID_WINDOWS = (1, 6, 12, 24)


@app.errorhandler(400)
def handle_400(err):
    return jsonify({"error": "Bad request.", "status": 400}), 400


@app.errorhandler(404)
def handle_404(err):
    return jsonify({"error": "Resource not found.", "status": 404}), 404


@app.errorhandler(405)
def handle_405(err):
    return jsonify({"error": "Method not allowed.", "status": 405}), 405


@app.errorhandler(413)
def handle_413(err):
    return jsonify({"error": "Request payload exceeds maximum allowed size.", "status": 413}), 413


@app.errorhandler(500)
def handle_500(err):
    logger.exception("Unhandled server error on %s %s", request.method, request.path)
    return jsonify({"error": "Internal server error.", "status": 500}), 500


@app.route("/api/prediction/<int:hours>h", methods=["GET", "POST"])
def get_prediction(hours):
    try:
        if hours not in VALID_WINDOWS:
            return jsonify({"error": f"Invalid window. Allowed values: {list(VALID_WINDOWS)}"}), 400

        context = None
        if request.method == "POST":
            context = request.get_json(silent=True)
            if not isinstance(context, dict):
                return jsonify({"error": "Invalid or missing JSON body."}), 400

        prediction = predictor.predict(hours, context=context)
        recommendation = recommender.get_recommendation(prediction)
        return jsonify({
            "id": f"pred_{hours}h_{prediction['timestamp']}",
            "predictedAt": prediction["timestamp"],
            "referenceTimestamp": prediction["referenceTimestamp"],
            "dataSource": prediction["dataSource"],
            "isLive": prediction["isLive"],
            "gridScope": prediction["gridScope"],
            "weatherAssumedConstant": prediction["weatherAssumedConstant"],
            "modelType": prediction["modelType"],
            "features": prediction["features"],
            "directHorizonsUsed": prediction.get("directHorizonsUsed", []),
            "dataPoints": prediction["data_points"],
            "bestChargingTime": recommendation["best_charging_time"],
            "bestApplianceTime": recommendation["best_appliance_time"],
            "recommendation": recommendation["text"],
            "recommendationStatus": recommendation["status"],
            "baselineIntensity": (
                recommendation["baseline"]["intensity"] if recommendation["baseline"] else None
            ),
            "baselineMethod": (
                recommendation["baseline"]["method"] if recommendation["baseline"] else None
            ),
            "estimatedCarbonSavingPercent": recommendation["estimated_carbon_saving_percent"],
            "recommendationDetails": recommendation,
        })
    except ModelUnavailableError as e:
        logger.warning("Prediction unavailable (%sh): %s", hours, e)
        return jsonify({"status": "unavailable", "error": str(e)}), 503
    except ValueError as e:
        return jsonify({"error": str(e)}), 400
    except HTTPException:
        raise
    except FileNotFoundError as e:
        logger.warning("Prediction dataset missing (%sh): %s", hours, e)
        return jsonify({"status": "unavailable", "error": "Historical dataset is unavailable."}), 503
    except Exception:
        logger.exception("Unhandled error during prediction (%sh)", hours)
        return jsonify({"error": "Internal server error.", "status": 500}), 500


@app.route("/api/prediction/live", methods=["GET"])
def get_live():
    payload = predictor.get_live_intensity()
    status_code = 200 if payload.get("isLive") else 503
    return jsonify(payload), status_code


@app.route("/api/recommendation", methods=["GET", "POST"])
def get_recommendation():
    device_type = request.args.get("device", "general")
    raw_hours = request.args.get("hours", "24")
    try:
        hours = int(raw_hours)
    except (TypeError, ValueError):
        return jsonify({"error": f"Invalid hours parameter. Allowed values: {list(VALID_WINDOWS)}"}), 400

    if hours not in VALID_WINDOWS:
        return jsonify({"error": f"Invalid planning window. Allowed values: {list(VALID_WINDOWS)}"}), 400

    prediction = None
    if request.method == "POST":
        body = request.get_json(silent=True)
        if not isinstance(body, dict):
            return jsonify({"error": "Invalid or missing JSON body."}), 400
        if "device" in body and body["device"] is not None:
            if not isinstance(body["device"], str) or not body["device"].strip():
                return jsonify({"error": "'device' must be a non-empty string."}), 400
            device_type = body["device"].strip()
        if "hours" in body and body["hours"] is not None:
            raw_post_hours = body["hours"]
            if (
                isinstance(raw_post_hours, bool)
                or not isinstance(raw_post_hours, int)
                or raw_post_hours not in VALID_WINDOWS
            ):
                return jsonify({"error": f"Invalid planning window. Allowed values: {list(VALID_WINDOWS)}"}), 400
            hours = raw_post_hours
        if "prediction" in body:
            if not isinstance(body["prediction"], dict):
                return jsonify({"error": "'prediction' must be a JSON object containing 'data_points'."}), 400
            prediction = body["prediction"]
        elif "context" in body:
            try:
                prediction = predictor.predict(hours, context=body["context"])
            except ModelUnavailableError as e:
                logger.warning("Recommendation model unavailable: %s", e)
                return jsonify({"status": "unavailable", "error": str(e)}), 503
            except ValueError as e:
                return jsonify({"error": str(e)}), 400
            except HTTPException:
                raise
            except Exception:
                logger.exception("Unhandled error during POST /api/recommendation prediction")
                return jsonify({"error": "Internal server error.", "status": 500}), 500
        else:
            return jsonify({"error": "POST body must contain either 'prediction' or 'context'."}), 400
    else:
        try:
            prediction = predictor.predict(hours)
        except (ModelUnavailableError, FileNotFoundError) as e:
            logger.warning("Recommendation forecast unavailable: %s", e)
            rec = recommender.get_recommendation_for_device(device_type, prediction=None)
            rec["error"] = "Forecast data is currently unavailable."
            return jsonify(rec), 503
        except ValueError as e:
            logger.warning("Recommendation dataset invalid: %s", e)
            rec = recommender.get_recommendation_for_device(device_type, prediction=None)
            rec["error"] = "Forecast data is currently unavailable."
            return jsonify(rec), 503
        except Exception:
            logger.exception("Unhandled error during GET /api/recommendation")
            return jsonify({"error": "Internal server error.", "status": 500}), 500

    rec = recommender.get_recommendation_for_device(device_type, prediction=prediction)
    if isinstance(prediction, dict):
        for key in ("isLive", "dataSource", "referenceTimestamp", "gridScope"):
            if key in prediction:
                rec[key] = prediction[key]

    status_code = 200 if rec.get("status") == "ok" else 503
    return jsonify(rec), status_code


@app.route("/api/gis/interpolate", methods=["POST"])
def spatial_interpolation():
    data = request.get_json(silent=True)
    if not isinstance(data, dict):
        return jsonify({"status": "unavailable", "error": "Invalid or missing JSON body."}), 400
    sensor_data = data.get("sensor_data", [])
    if not isinstance(sensor_data, list):
        return jsonify({"error": "'sensor_data' must be a list of sensor reading objects."}), 400
    try:
        result = predictor.spatial_interpolation(
            sensor_data,
            data.get("grid_resolution", 12),
        )
        status_code = 200 if result.get("status") == "ok" else 503
        return jsonify(result), status_code
    except ValueError as e:
        return jsonify({"error": str(e)}), 400
    except HTTPException:
        raise
    except Exception:
        logger.exception("Unhandled error during spatial interpolation")
        return jsonify({"error": "Internal server error.", "status": 500}), 500


@app.route("/health", methods=["GET"])
def health():
    is_ready = predictor.is_ready
    dataset_available = os.path.isfile(predictor.dataset_path)
    payload = {
        "status": "healthy" if is_ready else "degraded",
        "service": "carbonwise-ai",
        "modelLoaded": is_ready,
        "datasetAvailable": dataset_available,
        "modelType": type(predictor.model).__name__ if is_ready else None,
        "featureCount": len(predictor.features),
        "directHorizonsLoaded": sorted(predictor.direct_models.keys()),
        "liveDataAvailable": False,
    }
    if not is_ready:
        payload["error"] = "Prediction model is unavailable."
    return jsonify(payload), (200 if is_ready else 503)


if __name__ == "__main__":
    host = os.getenv("AI_SERVER_HOST", "0.0.0.0")
    port = _parse_positive_int_env("AI_SERVER_PORT", 5000, min_value=1, max_value=65535)
    app.run(host=host, port=port, debug=False)
