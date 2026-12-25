-- CarbonWise Database Schema - PostgreSQL
-- Baseline canonical schema (idempotent). Compatible with PostgreSQL 15+ and Render PostgreSQL.
-- IMPORTANT: Run migrations in sql/migrations/ for incremental upgrades on existing databases;
-- do NOT drop or truncate existing production tables.

CREATE TABLE IF NOT EXISTS users (
    id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(100) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL CHECK (role IN ('CONSUMER', 'CITY_ADMIN', 'SYSTEM_ADMIN')),
    phone VARCHAR(20),
    city VARCHAR(50),
    profile_image VARCHAR(255),
    is_verified BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS cities (
    id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    state VARCHAR(50) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL,
    longitude DOUBLE PRECISION NOT NULL,
    radius_km DOUBLE PRECISION,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS devices (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    type VARCHAR(30) NOT NULL CHECK (type IN ('SMART_PLUG', 'EV_CHARGER', 'AIR_CONDITIONER', 'WASHING_MACHINE', 'WATER_HEATER')),
    power_rating DOUBLE PRECISION NOT NULL CHECK (power_rating > 0),
    is_active BOOLEAN NOT NULL DEFAULT FALSE,
    is_scheduled BOOLEAN NOT NULL DEFAULT FALSE,
    schedule_id VARCHAR(36),
    mqtt_topic VARCHAR(100),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS schedules (
    id VARCHAR(36) PRIMARY KEY,
    device_id VARCHAR(36) NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
    user_id VARCHAR(36) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    start_time TIMESTAMP NOT NULL,
    end_time TIMESTAMP NOT NULL,
    is_ai_recommended BOOLEAN NOT NULL DEFAULT FALSE,
    estimated_carbon_saving DOUBLE PRECISION,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'RUNNING', 'COMPLETED', 'CANCELLED')),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP,
    CHECK (end_time > start_time)
);

CREATE TABLE IF NOT EXISTS carbon_intensity (
    id BIGSERIAL PRIMARY KEY,
    intensity DOUBLE PRECISION NOT NULL CHECK (intensity >= 0),
    solar_wind_percent DOUBLE PRECISION NOT NULL CHECK (solar_wind_percent >= 0 AND solar_wind_percent <= 100),
    hydro_percent DOUBLE PRECISION NOT NULL CHECK (hydro_percent >= 0 AND hydro_percent <= 100),
    gas_percent DOUBLE PRECISION NOT NULL CHECK (gas_percent >= 0 AND gas_percent <= 100),
    coal_percent DOUBLE PRECISION NOT NULL CHECK (coal_percent >= 0 AND coal_percent <= 100),
    region VARCHAR(50),
    timestamp TIMESTAMP NOT NULL,
    status VARCHAR(20) CHECK (status IN ('CLEAN', 'MODERATE', 'DIRTY', 'CRITICAL'))
);

CREATE TABLE IF NOT EXISTS sensors (
    id VARCHAR(36) PRIMARY KEY,
    city_id VARCHAR(36) NOT NULL REFERENCES cities(id),
    name VARCHAR(100) NOT NULL,
    type VARCHAR(20) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL CHECK (latitude >= -90 AND latitude <= 90),
    longitude DOUBLE PRECISION NOT NULL CHECK (longitude >= -180 AND longitude <= 180),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    mqtt_topic VARCHAR(100),
    last_reading TIMESTAMP,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS sensor_data (
    id BIGSERIAL PRIMARY KEY,
    sensor_id VARCHAR(36) NOT NULL REFERENCES sensors(id),
    co2 DOUBLE PRECISION NOT NULL CHECK (co2 >= 0 AND co2 <= 50000),
    pm25 DOUBLE PRECISION NOT NULL CHECK (pm25 >= 0 AND pm25 <= 2000),
    pm10 DOUBLE PRECISION NOT NULL CHECK (pm10 >= 0 AND pm10 <= 2000),
    temperature DOUBLE PRECISION NOT NULL CHECK (temperature >= -50 AND temperature <= 85),
    humidity DOUBLE PRECISION NOT NULL CHECK (humidity >= 0 AND humidity <= 100),
    timestamp TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS notifications (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type VARCHAR(30) NOT NULL CHECK (type IN ('GRID_CLEAN', 'GRID_DIRTY', 'BEST_CHARGING', 'DEVICE_COMPLETED', 'HIGH_POLLUTION', 'WEATHER_ALERT', 'DAILY_REPORT')),
    title VARCHAR(100) NOT NULL,
    message TEXT NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS reports (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type VARCHAR(10) NOT NULL CHECK (type IN ('DAILY', 'WEEKLY', 'MONTHLY')),
    start_date TIMESTAMP NOT NULL,
    end_date TIMESTAMP NOT NULL,
    total_carbon_used DOUBLE PRECISION NOT NULL,
    total_carbon_saved DOUBLE PRECISION NOT NULL,
    total_electricity_used DOUBLE PRECISION NOT NULL,
    renewable_percentage DOUBLE PRECISION NOT NULL,
    device_count INTEGER,
    pdf_url VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS energy_sources (
    id BIGSERIAL PRIMARY KEY,
    region VARCHAR(50) NOT NULL,
    source_type VARCHAR(30) NOT NULL,
    percentage DOUBLE PRECISION NOT NULL,
    timestamp TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS renewable_data (
    id BIGSERIAL PRIMARY KEY,
    region VARCHAR(50) NOT NULL,
    renewable_percentage DOUBLE PRECISION NOT NULL,
    solar_generation DOUBLE PRECISION,
    wind_generation DOUBLE PRECISION,
    hydro_generation DOUBLE PRECISION,
    timestamp TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS carbon_history (
    id BIGSERIAL PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    carbon_used DOUBLE PRECISION NOT NULL,
    carbon_saved DOUBLE PRECISION NOT NULL,
    electricity_used DOUBLE PRECISION NOT NULL,
    renewable_percentage DOUBLE PRECISION,
    period VARCHAR(10) NOT NULL,
    timestamp TIMESTAMP NOT NULL
);

CREATE TABLE IF NOT EXISTS ai_models (
    id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    type VARCHAR(20) NOT NULL CHECK (type IN ('KRIGING', 'LSTM', 'RANDOM_FOREST')),
    version VARCHAR(20) NOT NULL,
    accuracy DOUBLE PRECISION,
    description TEXT,
    file_path VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS logs (
    id BIGSERIAL PRIMARY KEY,
    user_id VARCHAR(36),
    action VARCHAR(50) NOT NULL,
    entity VARCHAR(50),
    entity_id VARCHAR(36),
    details TEXT,
    timestamp TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Indexes
CREATE INDEX IF NOT EXISTS idx_devices_user ON devices(user_id);
CREATE INDEX IF NOT EXISTS idx_devices_type ON devices(type);
CREATE INDEX IF NOT EXISTS idx_schedules_user ON schedules(user_id);
CREATE INDEX IF NOT EXISTS idx_schedules_device ON schedules(device_id);
CREATE INDEX IF NOT EXISTS idx_schedules_status_start ON schedules(status, start_time);
CREATE INDEX IF NOT EXISTS idx_carbon_timestamp ON carbon_intensity(timestamp);
CREATE INDEX IF NOT EXISTS idx_carbon_region_timestamp ON carbon_intensity(region, timestamp);
CREATE INDEX IF NOT EXISTS idx_sensor_data_sensor ON sensor_data(sensor_id);
CREATE INDEX IF NOT EXISTS idx_sensor_data_sensor_timestamp ON sensor_data(sensor_id, timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_sensor_data_timestamp ON sensor_data(timestamp);
CREATE INDEX IF NOT EXISTS idx_notifications_user ON notifications(user_id);
CREATE INDEX IF NOT EXISTS idx_notifications_user_unread ON notifications(user_id, is_read);
CREATE INDEX IF NOT EXISTS idx_reports_user_type ON reports(user_id, type);
CREATE INDEX IF NOT EXISTS idx_sensors_city ON sensors(city_id);
CREATE INDEX IF NOT EXISTS idx_carbon_history_user_timestamp ON carbon_history(user_id, timestamp DESC);
