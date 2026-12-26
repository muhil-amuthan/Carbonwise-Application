BEGIN;
ALTER TABLE users ADD COLUMN IF NOT EXISTS firebase_uid VARCHAR(128);
CREATE UNIQUE INDEX IF NOT EXISTS users_firebase_uid_unique ON users(firebase_uid);
-- The standard baseline role CHECK must be extended without promoting any existing account.
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('USER','CONSUMER','INDUSTRIAL','CITY_ADMIN','SYSTEM_ADMIN'));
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
COMMIT;
