package com.carbonwise.controller;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.exception.GlobalExceptionHandler;
import com.carbonwise.repository.SensorDataRepository;
import com.carbonwise.repository.SensorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class GisControllerTest {

    @Mock
    private SensorRepository sensorRepository;

    @Mock
    private SensorDataRepository sensorDataRepository;

    @Mock
    private AiServiceClient aiServiceClient;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        GisController controller = new GisController(sensorRepository, sensorDataRepository, aiServiceClient);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void returnsBadRequestForMalformedSensorDataPayload() throws Exception {
        mockMvc.perform(post("/api/gis/interpolate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sensor_data\":\"invalid\",\"grid_resolution\":12}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"));
    }

    @Test
    void returns503WhenSpatialInterpolationIsUnavailable() throws Exception {
        when(aiServiceClient.getSpatialInterpolation(anyList(), anyInt()))
                .thenReturn(Map.of(
                        "status", "unavailable",
                        "error", "No sensor readings available for spatial interpolation.",
                        "gridResolution", 12,
                        "totalCells", 0,
                        "grid", List.of()));

        mockMvc.perform(post("/api/gis/interpolate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sensor_data\":[],\"grid_resolution\":12}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("unavailable"))
                .andExpect(jsonPath("$.totalCells").value(0));
    }

    @Test
    void returnsOkWhenUpstreamSpatialInterpolationSucceeds() throws Exception {
        when(aiServiceClient.getSpatialInterpolation(anyList(), anyInt()))
                .thenReturn(Map.of(
                        "status", "ok",
                        "method", "idw",
                        "gridResolution", 8,
                        "totalCells", 64));

        mockMvc.perform(post("/api/gis/interpolate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sensor_data\":[{\"latitude\":13.08,\"longitude\":80.27,\"intensity\":250.0}],\"grid_resolution\":8}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.totalCells").value(64));
    }
}
