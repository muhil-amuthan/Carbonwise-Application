package com.carbonwise.ai;

import com.carbonwise.config.AiRestTemplateConfig;
import com.carbonwise.dto.DeviceRecommendationDTO;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.exception.AiServiceUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AiServiceClientTest {

    @Test
    @SuppressWarnings("deprecation")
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
              "estimatedCarbonSavingPercent": 15.2,
              "recommendationDetails": {
                "status": "ok",
                "bestChargingTime": "10:00 - 14:00",
                "bestApplianceTime": "11:00 - 13:00",
                "estimatedCarbonSavingPercent": 15.2,
                "estimatedCarbonSavingGco2eqPerKwh": 97.28,
                "planningWindowHours": 24,
                "summary": "Best 4h EV charging window: 10:00 - 14:00",
                "evCharger": {
                  "window": "10:00 - 14:00",
                  "durationHours": 4,
                  "averageIntensity": 542.72
                }
              }
            }
            """;

        server.expect(requestTo("http://ai.local:5000/api/prediction/24h"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(flaskJson, MediaType.APPLICATION_JSON));

        PredictionDTO dto = client.getPrediction(24);
        assertEquals("ok", dto.getStatus());
        assertEquals("IN_NATIONAL_GRID_PROXY", dto.getGridScope());
        assertEquals(Boolean.FALSE, dto.getIsLive());
        assertEquals(1, dto.getDataPoints().size());
        assertEquals(709.82, dto.getDataPoints().get(0).getPredictedIntensity());
        assertEquals(10.45, dto.getDataPoints().get(0).getPredictionStd());
        assertEquals("direct_persistence_blend", dto.getDataPoints().get(0).getForecastStrategy());
        assertNull(dto.getDataPoints().get(0).getConfidence());
        assertNotNull(dto.getRecommendationDetails());
        assertEquals("10:00 - 14:00", dto.getRecommendationDetails().getBestChargingTime());
        assertEquals(97.28, dto.getRecommendationDetails().getEstimatedCarbonSavingGco2eqPerKwh());
        assertEquals(24, dto.getRecommendationDetails().getPlanningWindowHours());
        assertEquals(542.72, dto.getRecommendationDetails().getEvCharger().getAverageIntensity());
        server.verify();
    }

    @Test
    void supportsLegacySnakeCaseRecommendationDetailsAliases() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        String legacyJson = """
            {
              "id": "pred_6h",
              "isLive": false,
              "dataPoints": [],
              "recommendationStatus": "ok",
              "recommendationDetails": {
                "status": "ok",
                "best_charging_time": "02:00 - 06:00",
                "best_appliance_time": "03:00 - 05:00",
                "estimated_carbon_saving_percent": 12.5,
                "estimated_carbon_saving_gco2eq_kwh": 75.0,
                "planning_window_hours": 6,
                "text": "Legacy snake_case payload",
                "ev_charger": {
                  "window": "02:00 - 06:00",
                  "durationHours": 4,
                  "averageIntensity": 525.0
                }
              }
            }
            """;

        server.expect(requestTo("http://ai.local:5000/api/prediction/6h"))
            .andRespond(withSuccess(legacyJson, MediaType.APPLICATION_JSON));

        PredictionDTO dto = client.getPrediction(6);
        assertEquals("02:00 - 06:00", dto.getRecommendationDetails().getBestChargingTime());
        assertEquals("03:00 - 05:00", dto.getRecommendationDetails().getBestApplianceTime());
        assertEquals(12.5, dto.getRecommendationDetails().getEstimatedCarbonSavingPercent());
        assertEquals(75.0, dto.getRecommendationDetails().getEstimatedCarbonSavingGco2eqPerKwh());
        assertEquals(6, dto.getRecommendationDetails().getPlanningWindowHours());
        assertEquals("Legacy snake_case payload", dto.getRecommendationDetails().getSummary());
        assertEquals(525.0, dto.getRecommendationDetails().getEvCharger().getAverageIntensity());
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

        AiServiceUnavailableException ex = assertThrows(
            AiServiceUnavailableException.class, () -> client.getPrediction(6));
        assertTrue(ex.getMessage().contains("Model missing"));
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
            .andExpect(jsonPath("$.sensor_data[0].longitude").value(80.27))
            .andExpect(jsonPath("$.sensor_data[0].intensity").value(250.0))
            .andRespond(withSuccess("{\"status\":\"ok\",\"totalCells\":64}", MediaType.APPLICATION_JSON));

        Map<String, Object> result = client.getSpatialInterpolation(
            List.of(Map.of("latitude", 13.08, "longitude", 80.27, "intensity", 250.0)),
            8
        );
        assertEquals("ok", result.get("status"));
        assertEquals(64, result.get("totalCells"));
        server.verify();
    }

    @Test
    void spatialInterpolationRejectsInvalidSensorReadingsAndGridResolution() {
        RestTemplate rt = new RestTemplate();
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        assertThrows(IllegalArgumentException.class,
            () -> client.getSpatialInterpolation(List.of(), 0));
        assertThrows(IllegalArgumentException.class,
            () -> client.getSpatialInterpolation(List.of(), 51));
        assertThrows(IllegalArgumentException.class,
            () -> client.getSpatialInterpolation(Collections.singletonList(null), 10));

        Map<String, Object> nanReading = new LinkedHashMap<>();
        nanReading.put("latitude", 13.08);
        nanReading.put("longitude", 80.27);
        nanReading.put("intensity", Double.NaN);
        assertThrows(IllegalArgumentException.class,
            () -> client.getSpatialInterpolation(List.of(nanReading), 10));

        Map<String, Object> badCoords = Map.of("latitude", 95.0, "longitude", 80.27, "intensity", 400.0);
        assertThrows(IllegalArgumentException.class,
            () -> client.getSpatialInterpolation(List.of(badCoords), 10));
    }

    @Test
    void spatialInterpolationHandlesUpstream503Gracefully() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        server.expect(requestTo("http://ai.local:5000/api/gis/interpolate"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"unavailable\",\"error\":\"No valid sensors\",\"totalCells\":0,\"grid\":[]}"));

        Map<String, Object> result = client.getSpatialInterpolation(
            List.of(Map.of("latitude", 13.08, "longitude", 80.27, "intensity", 250.0)),
            8
        );
        assertEquals("unavailable", result.get("status"));
        assertEquals(0, result.get("totalCells"));
        server.verify();
    }

    @Test
    void recommendationParsesCamelCaseResponseAndHandlesUpstream503() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        String okJson = """
            {
              "status": "ok",
              "deviceType": "EV_CHARGER",
              "durationHours": 4,
              "priority": "high",
              "usedDefaultProfile": false,
              "idealWindow": "02:00 - 06:00",
              "startTime": "2026-12-20T02:00:00",
              "endTime": "2026-12-20T06:00:00",
              "averageIntensity": 510.25,
              "baselineIntensity": 600.0,
              "baselineMethod": "window_average",
              "savingGco2eqPerKwh": 89.75,
              "estimatedCarbonSavingPercent": 14.96,
              "estimatedCarbonSaving": "14.96% reduction",
              "planningWindowHours": 24,
              "isLive": false,
              "dataSource": "historical_dataset",
              "gridScope": "IN_NATIONAL_GRID_PROXY"
            }
            """;

        server.expect(requestTo("http://ai.local:5000/api/recommendation?device=EV_CHARGER&hours=24"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(okJson, MediaType.APPLICATION_JSON));

        DeviceRecommendationDTO dto = client.getRecommendation("EV_CHARGER", 24);
        assertEquals("ok", dto.getStatus());
        assertEquals("EV_CHARGER", dto.getDeviceType());
        assertEquals("02:00 - 06:00", dto.getIdealWindow());
        assertEquals(89.75, dto.getSavingGco2eqPerKwh());
        assertEquals(14.96, dto.getEstimatedCarbonSavingPercent());
        assertEquals(24, dto.getPlanningWindowHours());
        server.verify();
        server.reset();

        server.expect(requestTo("http://ai.local:5000/api/recommendation?device=EV_CHARGER&hours=1"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"unavailable\",\"deviceType\":\"EV_CHARGER\",\"planningWindowHours\":0}"));

        DeviceRecommendationDTO unavailable = client.getRecommendation("EV_CHARGER", 1);
        assertEquals("unavailable", unavailable.getStatus());
        assertEquals("EV_CHARGER", unavailable.getDeviceType());
        server.verify();
    }

    @Test
    void invalidHorizonsThrowIllegalArgumentException() {
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", new RestTemplate());

        assertThrows(IllegalArgumentException.class, () -> client.getPrediction(0));
        assertThrows(IllegalArgumentException.class, () -> client.getPrediction(5));
        assertThrows(IllegalArgumentException.class, () -> client.getRecommendation("EV_CHARGER", 7));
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

    @Test
    void aiRestTemplateConfigValidatesPositiveTimeouts() {
        AiRestTemplateConfig config = new AiRestTemplateConfig();
        RestTemplate configured = config.aiRestTemplate(2500, 7500);
        assertNotNull(configured);
        assertInstanceOf(SimpleClientHttpRequestFactory.class, configured.getRequestFactory());

        assertThrows(IllegalArgumentException.class, () -> config.aiRestTemplate(0, 5000));
        assertThrows(IllegalArgumentException.class, () -> config.aiRestTemplate(3000, -10));
    }

    @Test
    void handlesConnectionRefusedAndReadTimeoutGracefullyWithoutCrashing() throws IOException {
        RestTemplate timedRt = new AiRestTemplateConfig().aiRestTemplate(400, 150);

        // 1. Unreachable / closed port
        int closedPort;
        try (ServerSocket tmp = new ServerSocket(0)) {
            closedPort = tmp.getLocalPort();
        }
        AiServiceClient unreachableClient = new AiServiceClient("http://127.0.0.1:" + closedPort, timedRt);
        assertFalse(unreachableClient.isHealthy());
        assertThrows(AiServiceUnavailableException.class, () -> unreachableClient.getPrediction(24));

        DeviceRecommendationDTO unreachRec = unreachableClient.getRecommendation("EV_CHARGER", 24);
        assertEquals("unavailable", unreachRec.getStatus());
        assertEquals(Boolean.FALSE, unreachRec.getIsLive());

        Map<String, Object> unreachGis = unreachableClient.getSpatialInterpolation(
            List.of(Map.of("latitude", 13.08, "longitude", 80.27, "intensity", 250.0)), 8);
        assertEquals("unavailable", unreachGis.get("status"));
        assertEquals(0, unreachGis.get("totalCells"));

        Map<String, Object> unreachLive = unreachableClient.getLiveStatus();
        assertEquals("unavailable", unreachLive.get("status"));
        assertEquals(Boolean.FALSE, unreachLive.get("isLive"));

        // 2. Real slow upstream socket exceeding 150ms read timeout
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (ServerSocket slowServer = new ServerSocket(0)) {
            int port = slowServer.getLocalPort();
            executor.submit(() -> {
                try (Socket clientSocket = slowServer.accept()) {
                    Thread.sleep(600);
                } catch (Exception ignored) {
                    // socket closed on test teardown
                }
            });

            AiServiceClient slowClient = new AiServiceClient("http://127.0.0.1:" + port, timedRt);
            assertThrows(AiServiceUnavailableException.class, () -> slowClient.getPrediction(24));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void healthCheckReflectsUpstreamHealthStatus() {
        RestTemplate rt = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        AiServiceClient client = new AiServiceClient("http://ai.local:5000", rt);

        server.expect(requestTo("http://ai.local:5000/health"))
            .andRespond(withSuccess("{\"status\":\"healthy\",\"modelLoaded\":true}", MediaType.APPLICATION_JSON));
        assertTrue(client.isHealthy());
        server.verify();
        server.reset();

        server.expect(requestTo("http://ai.local:5000/health"))
            .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"degraded\"}"));
        assertFalse(client.isHealthy());
        server.verify();
    }
}
