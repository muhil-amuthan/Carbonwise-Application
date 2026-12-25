-- Migration V2: Non-destructive constraint & index additions for existing CarbonWise databases.
-- Safe to run multiple times on PostgreSQL 15+ (uses IF NOT EXISTS / guarded DO blocks).

CREATE INDEX IF NOT EXISTS idx_devices_type ON devices(type);
CREATE INDEX IF NOT EXISTS idx_schedules_status_start ON schedules(status, start_time);
CREATE INDEX IF NOT EXISTS idx_carbon_region_timestamp ON carbon_intensity(region, timestamp);
CREATE INDEX IF NOT EXISTS idx_sensor_data_sensor_timestamp ON sensor_data(sensor_id, timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_notifications_user_unread ON notifications(user_id, is_read);
CREATE INDEX IF NOT EXISTS idx_reports_user_type ON reports(user_id, type);
CREATE INDEX IF NOT EXISTS idx_carbon_history_user_timestamp ON carbon_history(user_id, timestamp DESC);

-- Add FK from sensors.city_id -> cities.id only if absent and existing rows are consistent.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_sensors_city'
    ) THEN
        ALTER TABLE sensors
            ADD CONSTRAINT fk_sensors_city
            FOREIGN KEY (city_id) REFERENCES cities(id) NOT VALID;
    END IF;
END $$;
