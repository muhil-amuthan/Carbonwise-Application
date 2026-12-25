-- V4: Real-world external data providers (grid carbon intensity, weather, renewables, health, audit)
-- Non-destructive & idempotent. Safe on existing PostgreSQL 15+ databases.

ALTER TABLE carbon_intensity ADD COLUMN IF NOT EXISTS source_provider VARCHAR(64);
ALTER TABLE carbon_intensity ADD COLUMN IF NOT EXISTS classification VARCHAR(20);
ALTER TABLE carbon_intensity ADD COLUMN IF NOT EXISTS is_live BOOLEAN DEFAULT FALSE;
ALTER TABLE carbon_intensity ADD COLUMN IF NOT EXISTS fetched_at TIMESTAMP;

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

CREATE INDEX IF NOT EXISTS idx_weather_region_time ON weather_observations(region, observed_at DESC);
CREATE INDEX IF NOT EXISTS idx_renewable_region_time ON renewable_snapshots(region, observed_at DESC);
CREATE INDEX IF NOT EXISTS idx_provider_audit_key_time ON provider_audit_logs(provider_key, created_at DESC);
