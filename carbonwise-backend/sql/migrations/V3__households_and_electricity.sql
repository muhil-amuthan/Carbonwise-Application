-- Migration V3: Household management, home location, and electricity consumption tables.
-- Non-destructive and idempotent (PostgreSQL 15+). Do NOT drop or alter existing data.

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

CREATE INDEX IF NOT EXISTS idx_households_user ON households(user_id);
CREATE INDEX IF NOT EXISTS idx_households_grid_region ON households(grid_region);
CREATE INDEX IF NOT EXISTS idx_electricity_household_period ON electricity_consumptions(household_id, period_start DESC);
CREATE INDEX IF NOT EXISTS idx_electricity_user ON electricity_consumptions(user_id);
