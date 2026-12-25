package com.carbonwise.controller;

import com.carbonwise.dto.SensorDTO;
import com.carbonwise.entity.SensorData;
import com.carbonwise.exception.UnauthorizedException;
import com.carbonwise.repository.SensorDataRepository;
import com.carbonwise.repository.SensorRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping("/api/sensor")
@RequiredArgsConstructor
public class SensorController {

    private final SensorDataRepository sensorDataRepository;
    private final SensorRepository sensorRepository;
    private final Environment environment;

    @Value("${iot.api-key:}")
    private String configuredApiKey;

    @PostMapping("/data")
    public ResponseEntity<Void> postSensorData(
            @RequestBody SensorDTO request,
            @RequestHeader(value = "X-API-Key", required = false) String apiKey) {
        if (configuredApiKey != null && !configuredApiKey.isBlank()) {
            byte[] expected = configuredApiKey.getBytes(StandardCharsets.UTF_8);
            byte[] provided = (apiKey == null ? "" : apiKey).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(expected, provided)) {
                throw new UnauthorizedException("Invalid or missing IoT API key.");
            }
        } else if (environment != null && environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("IOT_API_KEY must be configured in production for sensor ingestion.");
        } else {
            log.warn("IOT_API_KEY is not configured; accepting sensor ingestion in non-prod mode without API key validation.");
        }

        validateSensorPayload(request);

        LocalDateTime ts = LocalDateTime.now();
        if (request.getTimestamp() != null && !request.getTimestamp().isBlank()) {
            try {
                ts = LocalDateTime.parse(request.getTimestamp());
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException("Invalid ISO-8601 timestamp format");
            }
        }

        SensorData data = SensorData.builder()
            .sensorId(request.getSensorId().trim())
            .co2(request.getCo2())
            .pm25(request.getPm25())
            .pm10(request.getPm10())
            .temperature(request.getTemperature())
            .humidity(request.getHumidity())
            .timestamp(ts)
            .build();
        sensorDataRepository.save(data);

        final LocalDateTime readingTime = ts;
        sensorRepository.findById(request.getSensorId().trim()).ifPresent(sensor -> {
            sensor.setLastReading(readingTime);
            sensorRepository.save(sensor);
        });

        return ResponseEntity.ok().build();
    }

    @GetMapping("/live")
    public ResponseEntity<List<SensorDTO>> getLiveSensorData() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(30);
        return ResponseEntity.ok(
            sensorDataRepository.findByTimestampAfter(cutoff).stream()
                .map(d -> SensorDTO.builder()
                    .sensorId(d.getSensorId())
                    .co2(d.getCo2())
                    .pm25(d.getPm25())
                    .pm10(d.getPm10())
                    .temperature(d.getTemperature())
                    .humidity(d.getHumidity())
                    .timestamp(d.getTimestamp() != null ? d.getTimestamp().toString() : null)
                    .build())
                .collect(Collectors.toList())
        );
    }

    private void validateSensorPayload(SensorDTO dto) {
        if (dto == null || dto.getSensorId() == null || dto.getSensorId().isBlank()) {
            throw new IllegalArgumentException("sensorId is required");
        }
        requireFiniteRange(dto.getCo2(), "co2", 0.0, 50000.0);
        requireFiniteRange(dto.getPm25(), "pm25", 0.0, 2000.0);
        requireFiniteRange(dto.getPm10(), "pm10", 0.0, 2000.0);
        requireFiniteRange(dto.getTemperature(), "temperature", -50.0, 85.0);
        requireFiniteRange(dto.getHumidity(), "humidity", 0.0, 100.0);
    }

    private void requireFiniteRange(Double value, String field, double min, double max) {
        if (value == null || !Double.isFinite(value) || value < min || value > max) {
            throw new IllegalArgumentException(
                String.format("%s must be a finite number between %.1f and %.1f", field, min, max)
            );
        }
    }
}
