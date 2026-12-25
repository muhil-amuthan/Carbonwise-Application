package com.carbonwise.mqtt;

import lombok.extern.slf4j.Slf4j;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Slf4j
@Service
public class MqttService {

    @Value("${mqtt.enabled:false}")
    private boolean enabled;

    @Value("${mqtt.broker}")
    private String broker;

    @Value("${mqtt.client-id}")
    private String clientId;

    @Value("${mqtt.topic-prefix}")
    private String topicPrefix;

    @Value("${mqtt.username:}")
    private String username;

    @Value("${mqtt.password:}")
    private String password;

    private MqttClient mqttClient;

    public synchronized void connect() throws MqttException {
        if (!enabled) {
            throw new IllegalStateException("MQTT integration is disabled (mqtt.enabled=false).");
        }
        MqttConnectOptions options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(10);
        options.setKeepAliveInterval(60);
        if (username != null && !username.isBlank()) {
            options.setUserName(username);
            options.setPassword((password == null ? "" : password).toCharArray());
        }
        mqttClient = new MqttClient(broker, clientId, new MemoryPersistence());
        mqttClient.connect(options);
        log.info("Connected to MQTT broker at {}", broker);
    }

    public synchronized void publish(String topic, String payload) throws MqttException {
        if (!enabled) {
            log.debug("Skipping MQTT publish to {} because mqtt.enabled=false", topic);
            return;
        }
        if (mqttClient == null || !mqttClient.isConnected()) connect();
        MqttMessage message = new MqttMessage(payload.getBytes(StandardCharsets.UTF_8));
        message.setQos(1);
        mqttClient.publish(topicPrefix + topic, message);
    }

    public synchronized void subscribe(String topic, MqttCallback callback) throws MqttException {
        if (!enabled) {
            log.debug("Skipping MQTT subscribe to {} because mqtt.enabled=false", topic);
            return;
        }
        if (mqttClient == null || !mqttClient.isConnected()) connect();
        mqttClient.setCallback(callback);
        mqttClient.subscribe(topicPrefix + topic);
    }

    public synchronized void disconnect() throws MqttException {
        if (mqttClient != null && mqttClient.isConnected()) mqttClient.disconnect();
    }
}
