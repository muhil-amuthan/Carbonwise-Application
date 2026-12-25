/*
 * CarbonWise Smart Plug Controller Firmware
 * ESP32-based relay controller for smart appliance scheduling.
 * Receives JSON ON/OFF commands scoped to DEVICE_ID via authenticated MQTT over TLS.
 *
 * SECURITY NOTE: Supply credentials and CA cert via local gitignored secrets.h.
 * STATUS: Hardware verification pending.
 */
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <PubSubClient.h>
#include <ArduinoJson.h>

#ifndef WIFI_SSID
#define WIFI_SSID "REPLACE_WITH_WIFI_SSID"
#endif
#ifndef WIFI_PASSWORD
#define WIFI_PASSWORD "REPLACE_WITH_WIFI_PASSWORD"
#endif
#ifndef MQTT_BROKER
#define MQTT_BROKER "mqtt.carbonwise.in"
#endif
#ifndef MQTT_PORT
#define MQTT_PORT 8883
#endif
#ifndef MQTT_USERNAME
#define MQTT_USERNAME "REPLACE_WITH_MQTT_USERNAME"
#endif
#ifndef MQTT_PASSWORD
#define MQTT_PASSWORD "REPLACE_WITH_MQTT_PASSWORD"
#endif
#ifndef DEVICE_ID
#define DEVICE_ID "smart_plug_01"
#endif

const char* CONTROL_TOPIC = "carbonwise/device/control";
const char* STATUS_TOPIC = "carbonwise/device/status";

#define RELAY_PIN 26
#define RETRY_INTERVAL_MS 5000UL

WiFiClientSecure espClient;
PubSubClient mqtt(espClient);
static unsigned long lastReconnect = 0;

void publish_status(const char* state) {
    StaticJsonDocument<160> doc;
    doc["deviceId"] = DEVICE_ID;
    doc["status"] = state;
    char out[160];
    size_t len = serializeJson(doc, out, sizeof(out));
    if (len > 0 && len < sizeof(out)) {
        mqtt.publish(STATUS_TOPIC, out);
    }
}

void callback(char* topic, byte* payload, unsigned int length) {
    (void)topic;
    StaticJsonDocument<256> doc;
    DeserializationError err = deserializeJson(doc, payload, length);
    if (err) {
        Serial.println("Invalid JSON control message; ignoring.");
        return;
    }

    const char* targetDevice = doc["deviceId"] | "";
    if (strcmp(targetDevice, DEVICE_ID) != 0) {
        return; // Command is for a different device
    }

    const char* action = doc["action"] | "";
    if (strcmp(action, "ON") == 0) {
        digitalWrite(RELAY_PIN, HIGH);
        Serial.println("Device ON");
        publish_status("ON");
    } else if (strcmp(action, "OFF") == 0) {
        digitalWrite(RELAY_PIN, LOW);
        Serial.println("Device OFF");
        publish_status("OFF");
    } else {
        Serial.println("Unsupported action; ignoring.");
    }
}

void ensure_wifi_and_mqtt() {
    if (WiFi.status() != WL_CONNECTED) {
        unsigned long now = millis();
        if (now - lastReconnect >= RETRY_INTERVAL_MS || lastReconnect == 0) {
            lastReconnect = now;
            WiFi.disconnect();
            WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
        }
        return;
    }

    if (!mqtt.connected()) {
        unsigned long now = millis();
        if (now - lastReconnect >= RETRY_INTERVAL_MS || lastReconnect == 0) {
            lastReconnect = now;
            if (mqtt.connect(DEVICE_ID, MQTT_USERNAME, MQTT_PASSWORD)) {
                Serial.println("MQTT Connected");
                mqtt.subscribe(CONTROL_TOPIC, 1);
                publish_status(digitalRead(RELAY_PIN) ? "ON" : "OFF");
            }
        }
    }
}

void setup() {
    Serial.begin(115200);
    pinMode(RELAY_PIN, OUTPUT);
    digitalWrite(RELAY_PIN, LOW); // Fail-safe OFF on boot
    WiFi.mode(WIFI_STA);
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
    // Configure CA certificate via espClient.setCACert(MQTT_ROOT_CA) before production flashing.
    mqtt.setServer(MQTT_BROKER, MQTT_PORT);
    mqtt.setCallback(callback);
}

void loop() {
    ensure_wifi_and_mqtt();
    if (mqtt.connected()) {
        mqtt.loop();
    }
}
