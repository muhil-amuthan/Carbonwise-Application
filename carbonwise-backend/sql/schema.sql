-- CarbonWise Database Schema - PostgreSQL
-- Baseline canonical schema (idempotent). Compatible with PostgreSQL 15+ and Render PostgreSQL.
-- IMPORTANT: Run migrations in sql/migrations/ for incremental upgrades on existing databases;
-- do NOT drop or truncate existing production tables.

CREATE TABLE IF NOT EXISTS users (
    id VARCHAR(36) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(100) NOT NULL UNIQUE,
    password VARCHAR(255) NOT NULL,
    firebase_uid VARCHAR(128) UNIQUE,
    role VARCHAR(20) NOT NULL CHECK (role IN ('USER', 'CONSUMER', 'INDUSTRIAL', 'CITY_ADMIN', 'SYSTEM_ADMIN')),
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
    status VARCHAR(20) CHECK (status IN ('CLEAN', 'MODERATE', 'DIRTY', 'CRITICAL')),
    source_provider VARCHAR(64),
    classification VARCHAR(20),
    is_live BOOLEAN DEFAULT FALSE,
    fetched_at TIMESTAMP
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

CREATE TABLE IF NOT EXISTS households (
    id VARCHAR(36) PRIMARY KEY,
    user_id VARCHAR(36) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    address VARCHAR(255),
    city VARCHAR(80),
    state VARCHAR(80),
    country VARCHAR(80) NOT NULL DEFAULT 'India',
    latitude DOUBLE PRECISION CHECK (latitude IS NULL OR (latitude >= -90 AND latitude <= 90)),
    longitude DOUBLE PRECISION CHECK (longitude IS NULL OR (longitude >= -180 AND longitude <= 180)),
    grid_region VARCHAR(50) NOT NULL DEFAULT 'UNSUPPORTED',
    location_source VARCHAR(20) NOT NULL DEFAULT 'MANUAL' CHECK (location_source IN ('MAP_PIN', 'SEARCH', 'GPS', 'MANUAL')),
    meter_number VARCHAR(64),
    occupants INTEGER CHECK (occupants IS NULL OR occupants > 0),
    area_sqm DOUBLE PRECISION CHECK (area_sqm IS NULL OR area_sqm > 0),
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP
);

CREATE TABLE IF NOT EXISTS electricity_consumptions (
    id VARCHAR(36) PRIMARY KEY,
    household_id VARCHAR(36) NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    user_id VARCHAR(36) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    entry_type VARCHAR(20) NOT NULL CHECK (entry_type IN ('DAILY', 'MONTHLY')),
    consumption_kwh DOUBLE PRECISION NOT NULL CHECK (consumption_kwh >= 0 AND consumption_kwh <= 1000000),
    meter_reading DOUBLE PRECISION CHECK (meter_reading IS NULL OR meter_reading >= 0),
    previous_meter_reading DOUBLE PRECISION CHECK (previous_meter_reading IS NULL OR previous_meter_reading >= 0),
    period_start TIMESTAMP NOT NULL,
    period_end TIMESTAMP NOT NULL,
    reading_source VARCHAR(25) NOT NULL DEFAULT 'MANUAL' CHECK (reading_source IN ('MANUAL', 'SMART_METER', 'UTILITY_BILL')),
    meter_id VARCHAR(64),
    notes VARCHAR(255),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (period_end > period_start),
    UNIQUE (household_id, entry_type, period_start, period_end)
);

CREATE TABLE IF NOT EXISTS provider_configs (
    provider_key VARCHAR(50) PRIMARY KEY,
    category VARCHAR(20) NOT NULL CHECK (category IN ('GRID', 'WEATHER', 'RENEWABLE')),
    display_name VARCHAR(100) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    is_preferred BOOLEAN NOT NULL DEFAULT FALSE,
    priority INTEGER NOT NULL DEFAULT 100 CHECK (priority >= 1),
    base_url VARCHAR(255),
    supported_regions TEXT,
    refresh_interval_seconds INTEGER NOT NULL DEFAULT 900 CHECK (refresh_interval_seconds >= 60),
    timeout_ms INTEGER NOT NULL DEFAULT 10000 CHECK (timeout_ms >= 1000 AND timeout_ms <= 60000),
    credential_env_key VARCHAR(120),
    encrypted_credential TEXT,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS provider_health (
    provider_key VARCHAR(50) PRIMARY KEY REFERENCES provider_configs(provider_key) ON DELETE CASCADE,
    status VARCHAR(30) NOT NULL CHECK (status IN ('HEALTHY', 'DEGRADED', 'UNCONFIGURED', 'RATE_LIMITED', 'AUTH_FAILED', 'TIMEOUT', 'ERROR', 'DISABLED')),
    last_attempt_at TIMESTAMP,
    last_success_at TIMESTAMP,
    last_error_code INTEGER,
    last_error_message TEXT,
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    latency_ms BIGINT,
    rate_limit_remaining INTEGER,
    rate_limit_reset_at TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS weather_observations (
    id BIGSERIAL PRIMARY KEY,
    provider VARCHAR(50) NOT NULL,
    region VARCHAR(64) NOT NULL,
    latitude DOUBLE PRECISION NOT NULL CHECK (latitude >= -90 AND latitude <= 90),
    longitude DOUBLE PRECISION NOT NULL CHECK (longitude >= -180 AND longitude <= 180),
    observation_type VARCHAR(20) NOT NULL CHECK (observation_type IN ('CURRENT', 'FORECAST')),
    temperature_c DOUBLE PRECISION,
    humidity_percent DOUBLE PRECISION CHECK (humidity_percent IS NULL OR (humidity_percent >= 0 AND humidity_percent <= 100)),
    wind_speed_ms DOUBLE PRECISION CHECK (wind_speed_ms IS NULL OR wind_speed_ms >= 0),
    cloud_coverage_percent DOUBLE PRECISION CHECK (cloud_coverage_percent IS NULL OR (cloud_coverage_percent >= 0 AND cloud_coverage_percent <= 100)),
    weather_condition VARCHAR(80),
    weather_description VARCHAR(200),
    observed_at TIMESTAMP NOT NULL,
    fetched_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_live BOOLEAN NOT NULL DEFAULT FALSE,
    classification VARCHAR(20) NOT NULL CHECK (classification IN ('MEASURED', 'ESTIMATED', 'FORECAST', 'UNAVAILABLE'))
);

CREATE TABLE IF NOT EXISTS renewable_snapshots (
    id BIGSERIAL PRIMARY KEY,
    provider VARCHAR(50) NOT NULL,
    region VARCHAR(64) NOT NULL,
    classification VARCHAR(20) NOT NULL CHECK (classification IN ('MEASURED', 'ESTIMATED', 'FORECAST', 'UNAVAILABLE')),
    renewable_percent DOUBLE PRECISION CHECK (renewable_percent IS NULL OR (renewable_percent >= 0 AND renewable_percent <= 100)),
    fossil_free_percent DOUBLE PRECISION CHECK (fossil_free_percent IS NULL OR (fossil_free_percent >= 0 AND fossil_free_percent <= 100)),
    solar_percent DOUBLE PRECISION CHECK (solar_percent IS NULL OR (solar_percent >= 0 AND solar_percent <= 100)),
    wind_percent DOUBLE PRECISION CHECK (wind_percent IS NULL OR (wind_percent >= 0 AND wind_percent <= 100)),
    hydro_percent DOUBLE PRECISION CHECK (hydro_percent IS NULL OR (hydro_percent >= 0 AND hydro_percent <= 100)),
    other_renewable_percent DOUBLE PRECISION CHECK (other_renewable_percent IS NULL OR (other_renewable_percent >= 0 AND other_renewable_percent <= 100)),
    solar_mw DOUBLE PRECISION CHECK (solar_mw IS NULL OR solar_mw >= 0),
    wind_mw DOUBLE PRECISION CHECK (wind_mw IS NULL OR wind_mw >= 0),
    hydro_mw DOUBLE PRECISION CHECK (hydro_mw IS NULL OR hydro_mw >= 0),
    total_mw DOUBLE PRECISION CHECK (total_mw IS NULL OR total_mw >= 0),
    source_note TEXT,
    observed_at TIMESTAMP NOT NULL,
    fetched_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_live BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS provider_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    actor_user_id VARCHAR(64),
    provider_key VARCHAR(50) NOT NULL,
    action VARCHAR(40) NOT NULL,
    details TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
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
CREATE INDEX IF NOT EXISTS idx_households_user ON households(user_id);
CREATE INDEX IF NOT EXISTS idx_households_grid_region ON households(grid_region);
CREATE INDEX IF NOT EXISTS idx_electricity_household_period ON electricity_consumptions(household_id, period_start DESC);
CREATE INDEX IF NOT EXISTS idx_electricity_user ON electricity_consumptions(user_id);
CREATE INDEX IF NOT EXISTS idx_weather_region_time ON weather_observations(region, observed_at DESC);
CREATE INDEX IF NOT EXISTS idx_renewable_region_time ON renewable_snapshots(region, observed_at DESC);
CREATE INDEX IF NOT EXISTS idx_provider_audit_key_time ON provider_audit_logs(provider_key, created_at DESC);

CREATE TABLE IF NOT EXISTS consumer_profiles (
  user_id VARCHAR(36) PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  address VARCHAR(255) NOT NULL,
  meter_number VARCHAR(64),
  household_size INTEGER NOT NULL CHECK (household_size BETWEEN 1 AND 100)
);
CREATE TABLE IF NOT EXISTS industry_profiles (
  user_id VARCHAR(36) PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  company_name VARCHAR(120) NOT NULL,
  industry_type VARCHAR(100) NOT NULL,
  facility_address VARCHAR(255) NOT NULL
);
