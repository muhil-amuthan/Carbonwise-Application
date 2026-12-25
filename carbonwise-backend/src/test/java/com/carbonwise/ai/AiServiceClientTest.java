package com.carbonwise.ai;

import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.exception.AiServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AiServiceClientTest {

    @Test
    void parsesFlaskPredictionPayloadIncludingPredictionStdAndBlendMetadata() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        String flaskJson = """
            {
              "id": "pred_24h_2026-12-20T10:00:00",
              "predictedAt": "2026-12-20T10:00:00",
              "referenceTimestamp": "2026-12-18T22:00:00",
              "dataSource": "historical_dataset",
              "isLive": false,
              "gridScope": "IN_NATIONAL_GRID_PROXY",
              "weatherAssumedConstant": true,
              "modelType": "RandomForestRegressor",
              "directHorizonsUsed": [6, 12, 24],
              "dataPoints": [
                {
                  "time": "2026-12-19T22:00:00",
                  "predictedIntensity": 709.82,
                  "horizonHours": 24,
                  "isRecursive": false,
                  "forecastStrategy": "direct_persistence_blend",
                  "predictionStd": 10.45,
                  "blendWeights": {"direct": 0.5, "persistence": 0.5},
                  "directModelPrediction": 703.26,
                  "persistencePrediction": 716.38,
                  "blendedPrediction": 709.82
                }
              ],
              "bestChargingTime": "10:00 - 14:00",
              "bestApplianceTime": "11:00 - 13:00",
              "recommendation": "Best 4h EV charging window: 10:00 - 14:00",
              "recommendationStatus": "ok",
              "baselineIntensity": 640.0,
              "baselineMethod": "window_average",
              "estimatedCarbonSavingPercent": 15.2
            }
            """;

        server.expect(requestTo("http://ai.local:5000/api/prediction/24h"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(flaskJson, MediaType.APPLICATION_JSON));

        PredictionDTO dto = client.getPrediction(24);
        assertEquals("IN_NATIONAL_GRID_PROXY", dto.getGridScope());
        assertEquals(Boolean.FALSE, dto.getIsLive());
        assertEquals(1, dto.getDataPoints().size());
        assertEquals(709.82, dto.getDataPoints().get(0).getPredictedIntensity());
        assertEquals(10.45, dto.getDataPoints().get(0).getPredictionStd());
        assertEquals("direct_persistence_blend", dto.getDataPoints().get(0).getForecastStrategy());
        assertNull(dto.getDataPoints().get(0).getConfidence());
        server.verify();
    }

    @Test
    void throwsUnavailableExceptionOnUpstream503() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        server.expect(requestTo("http://ai.local:5000/api/prediction/6h"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"unavailable\",\"error\":\"Model missing\"}"));

        assertThrows(AiServiceUnavailableException.class, () -> client.getPrediction(6));
        server.verify();
    }

    @Test
    void spatialInterpolationReturnsUnavailableWhenNoSensorDataWithoutCallingFlask() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        Map<String, Object> result = client.getSpatialInterpolation(List.of(), 12);
        assertEquals("unavailable", result.get("status"));
        assertEquals(0, result.get("totalCells"));
        server.verify();
    }

    @Test
    void spatialInterpolationPostsSensorDataAndResolution() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        server.expect(requestTo("http://ai.local:5000/api/gis/interpolate"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(jsonPath("$.grid_resolution").value(8))
            .andExpect(jsonPath("$.sensor_data[0].latitude").value(13.08))
            .andRespond(withSuccess("{\"status\":\"ok\",\"totalCells\":64}", MediaType.APPLICATION_JSON));

        Map<String, Object> result = client.getSpatialInterpolation(
            List.of(Map.of("latitude", 13.08, "longitude", 80.27, "intensity", 250.0)),
            8
        );
        assertEquals("ok", result.get("status"));
        server.verify();
    }

    @Test
    void liveStatusHandlesIntentional503HonestPayload() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        server.expect(requestTo("http://ai.local:5000/api/prediction/live"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"unavailable\",\"isLive\":false,\"message\":\"No live feed\"}"));

        Map<String, Object> status = client.getLiveStatus();
        assertEquals("unavailable", status.get("status"));
        assertEquals(Boolean.FALSE, status.get("isLive"));
        server.verify();
    }
}
