/*
 * CarbonWise EV Charger Controller (TEMPLATE — NOT SAFETY-CERTIFIED)
 * ESP32 relay controller stub listening for device-scoped MQTT ON/OFF commands.
 *
 * IMPORTANT SAFETY & STATUS NOTICE:
 * - Do NOT connect directly to mains EVSE power without certified contactor,
 *   J1772/Type-2 pilot signaling, RCD/GFCI protection, and hardware interlocks.
 * - Supply credentials and TLS CA certificate via local gitignored secrets.h.
 * - Hardware verification pending.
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
#define DEVICE_ID "ev_charger_01"
#endif

const char* CONTROL_TOPIC = "carbonwise/device/control";
const char* STATUS_TOPIC = "carbonwise/device/status";

#define CHARGER_RELAY_PIN 27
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
    if (deserializeJson(doc, payload, length)) return;
    if (strcmp(doc["deviceId"] | "", DEVICE_ID) != 0) return;

    const char* action = doc["action"] | "";
    if (strcmp(action, "ON") == 0) {
        digitalWrite(CHARGER_RELAY_PIN, HIGH);
        publish_status("ON");
    } else if (strcmp(action, "OFF") == 0) {
        digitalWrite(CHARGER_RELAY_PIN, LOW);
        publish_status("OFF");
    }
}

void setup() {
    Serial.begin(115200);
    pinMode(CHARGER_RELAY_PIN, OUTPUT);
    digitalWrite(CHARGER_RELAY_PIN, LOW); // Fail-safe OFF on boot
    WiFi.mode(WIFI_STA);
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
    // Configure CA certificate via espClient.setCACert(MQTT_ROOT_CA) before production flashing.
    mqtt.setServer(MQTT_BROKER, MQTT_PORT);
    mqtt.setCallback(callback);
}

void loop() {
    unsigned long now = millis();
    if (WiFi.status() != WL_CONNECTED) {
        digitalWrite(CHARGER_RELAY_PIN, LOW); // Fail-safe OFF if connectivity lost
        if (now - lastReconnect >= RETRY_INTERVAL_MS || lastReconnect == 0) {
            lastReconnect = now;
            WiFi.disconnect();
            WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
        }
        return;
    }

    if (!mqtt.connected()) {
        if (now - lastReconnect >= RETRY_INTERVAL_MS || lastReconnect == 0) {
            lastReconnect = now;
            if (mqtt.connect(DEVICE_ID, MQTT_USERNAME, MQTT_PASSWORD)) {
                mqtt.subscribe(CONTROL_TOPIC, 1);
                publish_status(digitalRead(CHARGER_RELAY_PIN) ? "ON" : "OFF");
            }
        }
        return;
    }
    mqtt.loop();
}
