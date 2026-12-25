import test from "node:test";
import assert from "node:assert/strict";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const U = require("../households-utils.js");

test("resolveGridRegion maps India coordinates to IN_NATIONAL_GRID_PROXY and others to UNSUPPORTED", () => {
  assert.equal(U.resolveGridRegion(13.0827, 80.2707, "India"), "IN_NATIONAL_GRID_PROXY");
  assert.equal(U.resolveGridRegion(52.52, 13.405, "Germany"), "UNSUPPORTED");
  assert.equal(U.resolveGridRegion(null, null, "India"), "IN_NATIONAL_GRID_PROXY");
  assert.equal(U.resolveGridRegion(null, null, "France"), "UNSUPPORTED");
});

test("validateHouseholdInput enforces name, coordinate pairing, and bounds", () => {
  assert.equal(U.validateHouseholdInput({ name: "Chennai Home", latitude: 13.08, longitude: 80.27, occupants: 4 }).length, 0);
  assert.ok(U.validateHouseholdInput({ name: "" }).length > 0);
  assert.ok(U.validateHouseholdInput({ name: "X", latitude: 13.08 }).length > 0);
  assert.ok(U.validateHouseholdInput({ name: "X", latitude: 120, longitude: 80 }).length > 0);
  assert.ok(U.validateHouseholdInput({ name: "X", occupants: 0 }).length > 0);
});

test("validateElectricityInput validates meter readings, kWh, and periods", () => {
  assert.equal(U.validateElectricityInput({
    entryType: "DAILY",
    consumptionKwh: 12.5,
    periodStart: "2026-12-20T00:00:00",
    periodEnd: "2026-12-21T00:00:00",
  }).length, 0);
  assert.equal(U.validateElectricityInput({
    entryType: "MONTHLY",
    previousMeterReading: 100,
    meterReading: 250,
    periodStart: "2026-11-01T00:00:00",
    periodEnd: "2026-12-01T00:00:00",
  }).length, 0);
  assert.ok(U.validateElectricityInput({
    entryType: "DAILY",
    previousMeterReading: 500,
    meterReading: 400,
    periodStart: "2026-12-20T00:00:00",
    periodEnd: "2026-12-21T00:00:00",
  }).length > 0);
  assert.ok(U.validateElectricityInput({
    entryType: "WEEKLY",
    consumptionKwh: 10,
    periodStart: "2026-12-20T00:00:00",
    periodEnd: "2026-12-21T00:00:00",
  }).length > 0);
});

test("calculateEmissionsKg computes exact formula and rejects invalid values", () => {
  assert.equal(U.calculateEmissionsKg(10, 716.38), 7.1638);
  assert.equal(U.calculateEmissionsKg(0, 500), 0);
  assert.equal(U.calculateEmissionsKg(-1, 500), null);
  assert.equal(U.calculateEmissionsKg(10, NaN), null);
});
