"""Static check verifying SQL schema/migrations (V1-V4) vs JPA entity tables & critical constraints.
NOTE: Does NOT replace real PostgreSQL 16 execution."""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
schema = (ROOT / "carbonwise-backend/sql/schema.sql").read_text(encoding="utf-8")
v2 = (ROOT / "carbonwise-backend/sql/migrations/V2__constraints_and_indexes.sql").read_text(encoding="utf-8")
v3 = (ROOT / "carbonwise-backend/sql/migrations/V3__households_and_electricity.sql").read_text(encoding="utf-8")
v4 = (ROOT / "carbonwise-backend/sql/migrations/V4__data_providers.sql").read_text(encoding="utf-8")

expected_tables = [
    "users", "cities", "devices", "schedules", "carbon_intensity",
    "sensors", "sensor_data", "notifications", "reports", "energy_sources",
    "renewable_data", "carbon_history", "ai_models", "logs",
    "households", "electricity_consumptions",
    "provider_configs", "provider_health", "weather_observations",
    "renewable_snapshots", "provider_audit_logs",
]

found_tables = set(re.findall(r"CREATE TABLE IF NOT EXISTS\s+(\w+)", schema, re.I))
missing = [t for t in expected_tables if t not in found_tables]
assert not missing, f"Missing tables in schema.sql: {missing}"

# Confirm every @Table(name = "...") entity in Java is present in schema.sql
java_root = ROOT / "carbonwise-backend/src/main/java"
entity_tables = set()
for java_file in java_root.rglob("*.java"):
    txt = java_file.read_text(encoding="utf-8", errors="ignore")
    for m in re.finditer(r'@Table\s*\(\s*name\s*=\s*"([^"]+)"', txt):
        entity_tables.add(m.group(1))
unmapped = sorted(entity_tables - found_tables)
assert not unmapped, f"JPA entities missing from schema.sql: {unmapped}"

# Confirm critical safety rules
assert "UNIQUE (household_id, entry_type, period_start, period_end)" in schema
assert "UNIQUE (household_id, entry_type, period_start, period_end)" in v3
assert "fk_sensors_city" in v2
for col in ("source_provider", "classification", "is_live", "fetched_at"):
    assert col in v4 and col in schema, f"Missing provenance column {col}"

print(f"PASS: {len(found_tables)} tables in schema.sql cover all {len(entity_tables)} JPA @Table entities.")
print(f"PASS: V2/V3/V4 critical constraints, FKs, unique keys, and provenance columns verified statically.")
