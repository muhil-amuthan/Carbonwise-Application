package com.carbonwise.service;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.dto.DeviceRecommendationDTO;
import com.carbonwise.dto.PredictionDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PredictionService {

    private final AiServiceClient aiServiceClient;

    public PredictionDTO getPrediction(int hours) {
        return aiServiceClient.getPrediction(hours);
    }

    public Map<String, Object> getLiveStatus() {
        return aiServiceClient.getLiveStatus();
    }

    public DeviceRecommendationDTO getRecommendation(String deviceType, int hours) {
        return aiServiceClient.getRecommendation(deviceType, hours);
    }

    public Map<String, Object> getSpatialInterpolation(
            List<Map<String, Object>> sensorData, int gridResolution) {
        return aiServiceClient.getSpatialInterpolation(sensorData, gridResolution);
    }
}
