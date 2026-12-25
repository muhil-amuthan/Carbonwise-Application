package com.carbonwise.service;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.dto.PredictionDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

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

    public Map<String, Object> getRecommendation(String device, int hours) {
        return aiServiceClient.getRecommendation(device, hours);
    }
}
