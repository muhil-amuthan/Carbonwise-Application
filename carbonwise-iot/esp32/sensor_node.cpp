/*
 * CarbonWise ESP32 Sensor Node Firmware
 * Hardware targets: CO2 (MH-Z19B on UART2), Temp/Humidity (DHT22 on GPIO 23),
 *                   PM2.5/PM10 (PMS5003 on UART1 - enable PMS5003_ENABLED once wired).
 * Transport: MQTT over TLS (port 8883 recommended) with broker credentials.
 *
 * SECURITY NOTE:
 * Supply WiFi, MQTT broker credentials, and CA certificate via a gitignored
 * `secrets.h` header before flashing. Never commit real credentials.
 *
 * STATUS: Hardware verification pending (physical ESP32 + sensors not attached in CI).
 */
#include <WiFi.h>
#include <WiFiClientSecure.h>
#include <PubSubClient.h>
#include <DHT.h>
#include <ArduinoJson.h>
#include <time.h>
#include <math.h>

// Define credentials in local gitignored secrets.h or override build flags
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
#ifndef MQTT_CLIENT_ID
#define MQTT_CLIENT_ID "esp32_sensor_01"
#endif

// Set to 1 only when PMS5003 UART particulate sensor is physically wired.
#ifndef PMS5003_ENABLED
#define PMS5003_ENABLED 0
#endif

const char* MQTT_TOPIC = "carbonwise/sensor/data";

#define DHT_PIN 23
#define DHT_TYPE DHT22
#define CO2_RX_PIN 16
#define CO2_TX_PIN 17
#define PM_RX_PIN 18
#define PM_TX_PIN 19
#define SENSOR_READ_INTERVAL_MS 30000UL
#define WIFI_RETRY_INTERVAL_MS 10000UL
#define MQTT_RETRY_INTERVAL_MS 5000UL

WiFiClientSecure espClient;
PubSubClient mqtt(espClient);
DHT dht(DHT_PIN, DHT_TYPE);

static unsigned long lastWifiRetry = 0;
static unsigned long lastMqttRetry = 0;
static unsigned long lastRead = 0;

void ensure_wifi() {
    if (WiFi.status() == WL_CONNECTED) return;
    unsigned long now = millis();
    if (now - lastWifiRetry < WIFI_RETRY_INTERVAL_MS && lastWifiRetry != 0) return;
    lastWifiRetry = now;
    Serial.println("Connecting to WiFi...");
    WiFi.disconnect();
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
}

void ensure_mqtt() {
    if (WiFi.status() != WL_CONNECTED || mqtt.connected()) return;
    unsigned long now = millis();
    if (now - lastMqttRetry < MQTT_RETRY_INTERVAL_MS && lastMqttRetry != 0) return;
    lastMqttRetry = now;
    Serial.print("Connecting to MQTT broker...");
    if (mqtt.connect(MQTT_CLIENT_ID, MQTT_USERNAME, MQTT_PASSWORD)) {
        Serial.println(" connected.");
    } else {
        Serial.print(" failed, rc=");
        Serial.println(mqtt.state());
    }
}

bool read_co2_ppm(float& outCo2) {
    byte cmd[9] = {0xFF, 0x01, 0x86, 0x00, 0x00, 0x00, 0x00, 0x00, 0x79};
    byte response[9] = {0};
    while (Serial2.available() > 0) Serial2.read();
    Serial2.write(cmd, 9);
    Serial2.flush();
    size_t n = Serial2.readBytes(response, 9);
    if (n != 9 || response[0] != 0xFF || response[1] != 0x86) {
        return false;
    }
    byte checksum = 0;
    for (int i = 1; i < 8; i++) checksum += response[i];
    checksum = (byte)(0xFF - checksum) + 1;
    if (response[8] != checksum) {
        return false;
    }
    int ppm = (response[2] << 8) + response[3];
    if (ppm < 0 || ppm > 50000) return false;
    outCo2 = (float)ppm;
    return true;
}

bool read_pms5003(float& outPm25, float& outPm10) {
#if PMS5003_ENABLED
    byte buf[32] = {0};
    if (Serial1.available() < 32) return false;
    if (Serial1.read() != 0x42) return false;
    if (Serial1.read() != 0x4D) return false;
    buf[0] = 0x42;
    buf[1] = 0x4D;
    if (Serial1.readBytes(&buf[2], 30) != 30) return false;
    uint16_t calc = 0;
    for (int i = 0; i < 30; i++) calc += buf[i];
    uint16_t expected = ((uint16_t)buf[30] << 8) | buf[31];
    if (calc != expected) return false;
    outPm25 = (float)(((uint16_t)buf[12] << 8) | buf[13]);
    outPm10 = (float)(((uint16_t)buf[14] << 8) | buf[15]);
    return (outPm25 <= 2000.0f && outPm10 <= 2000.0f);
#else
    (void)outPm25;
    (void)outPm10;
    return false;
#endif
}

bool get_iso_timestamp(char* out, size_t outSize) {
    struct tm timeinfo;
    if (!getLocalTime(&timeinfo, 100)) return false;
    return strftime(out, outSize, "%Y-%m-%dT%H:%M:%S", &timeinfo) > 0;
}

void publish_sensor_data(float co2, bool hasPm, float pm25, float pm10, float temp, float humidity) {
    StaticJsonDocument<320> doc;
    doc["sensorId"] = MQTT_CLIENT_ID;
    doc["co2"] = co2;
    if (hasPm) {
        doc["pm25"] = pm25;
        doc["pm10"] = pm10;
    } else {
        // Explicitly omit/null missing particulate sensor values rather than fabricating 0.0.
        doc["pm25"] = nullptr;
        doc["pm10"] = nullptr;
        doc["pmSensorAvailable"] = false;
    }
    doc["temperature"] = temp;
    doc["humidity"] = humidity;

    char isoTs[25];
    if (get_iso_timestamp(isoTs, sizeof(isoTs))) {
        doc["timestamp"] = isoTs;
    }

    char buffer[320];
    size_t len = serializeJson(doc, buffer, sizeof(buffer));
    if (len == 0 || len >= sizeof(buffer)) {
        Serial.println("JSON serialization failed; skipping publish.");
        return;
    }
    if (!mqtt.publish(MQTT_TOPIC, buffer)) {
        Serial.println("MQTT publish failed.");
    }
}

void setup() {
    Serial.begin(115200);
    dht.begin();
    Serial2.setTimeout(500);
    Serial2.begin(9600, SERIAL_8N1, CO2_RX_PIN, CO2_TX_PIN);
#if PMS5003_ENABLED
    Serial1.setTimeout(500);
    Serial1.begin(9600, SERIAL_8N1, PM_RX_PIN, PM_TX_PIN);
#endif
    WiFi.mode(WIFI_STA);
    WiFi.begin(WIFI_SSID, WIFI_PASSWORD);
    configTime(0, 0, "pool.ntp.org", "time.nist.gov");

    // Configure CA certificate via espClient.setCACert(MQTT_ROOT_CA) before production flashing.
    mqtt.setServer(MQTT_BROKER, MQTT_PORT);
}

void loop() {
    ensure_wifi();
    ensure_mqtt();
    if (mqtt.connected()) {
        mqtt.loop();
    }

    unsigned long now = millis();
    if (now - lastRead >= SENSOR_READ_INTERVAL_MS) {
        lastRead = now;
        if (!mqtt.connected()) {
            Serial.println("MQTT offline; skipping sensor publish.");
            return;
        }

        float co2 = 0.0f;
        float temp = dht.readTemperature();
        float humidity = dht.readHumidity();

        // Use isnan() because (NaN != NaN) is always true in IEEE-754 floating point.
        if (isnan(temp) || isnan(humidity) || temp < -50.0f || temp > 85.0f || humidity < 0.0f || humidity > 100.0f) {
            Serial.println("Invalid DHT22 reading; skipping publish.");
            return;
        }
        if (!read_co2_ppm(co2)) {
            Serial.println("Invalid MH-Z19B CO2 reading; skipping publish.");
            return;
        }

        float pm25 = 0.0f;
        float pm10 = 0.0f;
        bool hasPm = read_pms5003(pm25, pm10);
        publish_sensor_data(co2, hasPm, pm25, pm10, temp, humidity);
    }
}
