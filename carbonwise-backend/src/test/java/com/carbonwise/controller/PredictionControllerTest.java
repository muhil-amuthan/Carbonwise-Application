package com.carbonwise.controller;

import com.carbonwise.dto.DeviceRecommendationDTO;
import com.carbonwise.dto.PredictionDTO;
import com.carbonwise.exception.AiServiceUnavailableException;
import com.carbonwise.exception.GlobalExceptionHandler;
import com.carbonwise.service.PredictionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class PredictionControllerTest {

    @Mock
    private PredictionService predictionService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        PredictionController controller = new PredictionController(predictionService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void returnsPredictionWithPredictionStdAndNullConfidence() throws Exception {
        PredictionDTO dto = PredictionDTO.builder()
                .id("pred_24h")
                .status("ok")
                .isLive(false)
                .gridScope("IN_NATIONAL_GRID_PROXY")
                .dataPoints(List.of(PredictionDTO.DataPoint.builder()
                        .time("2026-12-20T00:00:00")
                        .predictedIntensity(695.4)
                        .predictionStd(11.2)
                        .horizonHours(24)
                        .forecastStrategy("direct_persistence_blend")
                        .build()))
                .bestChargingTime("02:00 - 06:00")
                .recommendationStatus("ok")
                .estimatedCarbonSavingPercent(14.0)
                .build();

        when(predictionService.getPrediction(24)).thenReturn(dto);

        mockMvc.perform(get("/api/prediction/24h"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.dataPoints[0].predictedIntensity").value(695.4))
                .andExpect(jsonPath("$.dataPoints[0].predictionStd").value(11.2))
                .andExpect(jsonPath("$.dataPoints[0].confidence").value(nullValue()));
    }

    @Test
    void mapsUnavailablePredictionToHttp503Json() throws Exception {
        when(predictionService.getPrediction(6))
                .thenThrow(new AiServiceUnavailableException("Carbon prediction service timed out."));

        mockMvc.perform(get("/api/prediction/6h"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.error").value("Service Unavailable"))
                .andExpect(jsonPath("$.isLive").value(false))
                .andExpect(jsonPath("$.message").value("Carbon prediction service timed out."));
    }

    @Test
    void returnsLiveStatusAndRecommendationWithHonestHttpStatus() throws Exception {
        when(predictionService.getLiveStatus())
                .thenReturn(Map.of("status", "unavailable", "isLive", false, "message", "No live feed"));

        mockMvc.perform(get("/api/prediction/live"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("unavailable"))
                .andExpect(jsonPath("$.isLive").value(false));

        DeviceRecommendationDTO recOk = DeviceRecommendationDTO.builder()
                .status("ok")
                .deviceType("EV_CHARGER")
                .planningWindowHours(24)
                .idealWindow("02:00 - 06:00")
                .estimatedCarbonSavingPercent(15.5)
                .isLive(false)
                .build();
        when(predictionService.getRecommendation("EV_CHARGER", 24)).thenReturn(recOk);

        mockMvc.perform(get("/api/prediction/recommendation")
                        .param("device", "EV_CHARGER")
                        .param("hours", "24"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.idealWindow").value("02:00 - 06:00"))
                .andExpect(jsonPath("$.estimatedCarbonSavingPercent").value(15.5));

        DeviceRecommendationDTO recDown = DeviceRecommendationDTO.builder()
                .status("unavailable")
                .deviceType("EV_CHARGER")
                .planningWindowHours(24)
                .isLive(false)
                .message("AI recommendation service is unreachable or timed out.")
                .build();
        when(predictionService.getRecommendation("EV_CHARGER", 12)).thenReturn(recDown);

        mockMvc.perform(get("/api/prediction/recommendation")
                        .param("device", "EV_CHARGER")
                        .param("hours", "12"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("unavailable"));

        when(predictionService.getRecommendation("EV_CHARGER", 7))
                .thenThrow(new IllegalArgumentException("Invalid prediction window: 7."));

        mockMvc.perform(get("/api/prediction/recommendation")
                        .param("device", "EV_CHARGER")
                        .param("hours", "7"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }
}
