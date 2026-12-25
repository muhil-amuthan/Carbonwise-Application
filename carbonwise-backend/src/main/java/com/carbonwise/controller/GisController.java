package com.carbonwise.controller;

import com.carbonwise.ai.AiServiceClient;
import com.carbonwise.entity.Sensor;
import com.carbonwise.entity.SensorData;
import com.carbonwise.repository.SensorDataRepository;
import com.carbonwise.repository.SensorRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/gis")
@RequiredArgsConstructor
public class GisController {

    private static final int LIVE_WINDOW_MINUTES = 30;

    private final SensorRepository sensorRepository;
    private final SensorDataRepository sensorDataRepository;
    private final AiServiceClient aiServiceClient;

    @GetMapping("/heatmap/carbon")
    public ResponseEntity<List<Map<String, Object>>> getCarbonHeatmap() {
        // Return only real registered sensors that have recent telemetry; never fabricate readings.
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(LIVE_WINDOW_MINUTES);
        List<Map<String, Object>> heatmap = new ArrayList<>();
        for (Sensor sensor : sensorRepository.findByIsActiveTrue()) {
            Optional<SensorData> latestOpt = sensorDataRepository.findTopBySensorIdOrderByTimestampDesc(sensor.getId());
            if (latestOpt.isEmpty() || latestOpt.get().getTimestamp().isBefore(cutoff)) {
                continue;
            }
            SensorData latest = latestOpt.get();
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("sensorId", sensor.getId());
            point.put("lat", sensor.getLatitude());
            point.put("lng", sensor.getLongitude());
            point.put("co2", latest.getCo2());
            point.put("pm25", latest.getPm25());
            point.put("radius", 1200);
            point.put("label", sensor.getName());
            point.put("timestamp", latest.getTimestamp().toString());
            point.put("isLive", true);
            heatmap.add(point);
        }
        return ResponseEntity.ok(heatmap);
    }

    @GetMapping("/sensors")
    public ResponseEntity<List<Map<String, Object>>> getSensors() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(LIVE_WINDOW_MINUTES);
        List<Map<String, Object>> sensors = new ArrayList<>();
        for (Sensor sensor : sensorRepository.findAll()) {
            Optional<SensorData> latestOpt = sensorDataRepository.findTopBySensorIdOrderByTimestampDesc(sensor.getId());
            boolean hasFreshReading = latestOpt.isPresent() && !latestOpt.get().getTimestamp().isBefore(cutoff);

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", sensor.getId());
            entry.put("name", sensor.getName());
            entry.put("lat", sensor.getLatitude());
            entry.put("lng", sensor.getLongitude());
            entry.put("type", sensor.getType());
            entry.put("status", hasFreshReading ? "ONLINE" : "NO_RECENT_DATA");
            entry.put("isLive", hasFreshReading);
            if (latestOpt.isPresent()) {
                SensorData latest = latestOpt.get();
                entry.put("co2", latest.getCo2());
                entry.put("pm25", latest.getPm25());
                entry.put("pm10", latest.getPm10());
                entry.put("temp", latest.getTemperature());
                entry.put("humidity", latest.getHumidity());
                entry.put("lastReading", latest.getTimestamp().toString());
            } else {
                entry.put("co2", null);
                entry.put("pm25", null);
                entry.put("temp", null);
                entry.put("lastReading", null);
            }
            sensors.add(entry);
        }
        return ResponseEntity.ok(sensors);
    }

    @GetMapping("/risk-zones")
    public ResponseEntity<List<Map<String, Object>>> getRiskZones() {
        // Compute elevated pollution zones strictly from fresh sensor readings (CO2 > 1000 ppm or PM2.5 > 60 ug/m3).
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(LIVE_WINDOW_MINUTES);
        List<Map<String, Object>> zones = new ArrayList<>();
        for (Sensor sensor : sensorRepository.findByIsActiveTrue()) {
            Optional<SensorData> latestOpt = sensorDataRepository.findTopBySensorIdOrderByTimestampDesc(sensor.getId());
            if (latestOpt.isEmpty() || latestOpt.get().getTimestamp().isBefore(cutoff)) {
                continue;
            }
            SensorData latest = latestOpt.get();
            if (latest.getCo2() > 1000.0 || latest.getPm25() > 60.0) {
                Map<String, Object> zone = new LinkedHashMap<>();
                zone.put("id", "RZ-" + sensor.getId());
                zone.put("name", sensor.getName());
                zone.put("lat", sensor.getLatitude());
                zone.put("lng", sensor.getLongitude());
                zone.put("radius", 1500);
                zone.put("riskLevel", latest.getPm25() > 120.0 || latest.getCo2() > 1500.0 ? "CRITICAL" : "HIGH");
                zone.put("reason", String.format("Observed CO2 %.1f ppm, PM2.5 %.1f ug/m3", latest.getCo2(), latest.getPm25()));
                zone.put("timestamp", latest.getTimestamp().toString());
                zones.add(zone);
            }
        }
        return ResponseEntity.ok(zones);
    }

    @PostMapping("/interpolate")
    @SuppressWarnings("unchecked")
    public ResponseEntity<Map<String, Object>> interpolate(@RequestBody Map<String, Object> body) {
        if (body == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        int resolution = 12;
        Object rawRes = body.get("grid_resolution");
        if (rawRes instanceof Number num) {
            resolution = num.intValue();
        } else if (rawRes != null) {
            throw new IllegalArgumentException("'grid_resolution' must be an integer between 1 and 50.");
        }

        Object rawSensors = body.get("sensor_data");
        List<Map<String, Object>> sensorData;
        if (rawSensors instanceof List<?> list) {
            sensorData = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    sensorData.add((Map<String, Object>) map);
                } else {
                    throw new IllegalArgumentException("Each entry in 'sensor_data' must be an object.");
                }
            }
        } else if (rawSensors == null) {
            sensorData = List.of();
        } else {
            throw new IllegalArgumentException("'sensor_data' must be a list of sensor reading objects.");
        }

        Map<String, Object> result = aiServiceClient.getSpatialInterpolation(sensorData, resolution);
        boolean ok = "ok".equals(result.get("status"));
        return ResponseEntity.status(ok ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(result);
    }
}
