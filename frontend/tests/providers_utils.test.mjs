import test from "node:test";
import assert from "node:assert/strict";
import utils from "../providers-utils.js";

test("classifyBadge labels live, predicted, stale, and unavailable honestly", () => {
  assert.deepEqual(utils.classifyBadge("MEASURED", false), { label: "Live / Measured", tone: "ok" });
  assert.deepEqual(utils.classifyBadge("PREDICTED", false), { label: "Predicted", tone: "info" });
  assert.deepEqual(utils.classifyBadge("MEASURED", true), { label: "Live / Measured (Stale)", tone: "warn" });
  assert.deepEqual(utils.classifyBadge("UNAVAILABLE", false), { label: "Unavailable", tone: "err" });
});

test("healthBadge maps provider health statuses correctly", () => {
  assert.equal(utils.healthBadge("HEALTHY").tone, "ok");
  assert.equal(utils.healthBadge("UNCONFIGURED").tone, "warn");
  assert.equal(utils.healthBadge("DISABLED").tone, "muted");
  assert.equal(utils.healthBadge("AUTH_FAILED").tone, "err");
});

test("formatMetric never fabricates missing numbers", () => {
  assert.equal(utils.formatMetric(null, "gCO₂e/kWh"), "Unavailable");
  assert.equal(utils.formatMetric(NaN, "%"), "Unavailable");
  assert.equal(utils.formatMetric(642.34, "gCO₂e/kWh", 1), "642.3 gCO₂e/kWh");
});

test("hasRealAdminToken rejects mock/demo tokens and non-admin roles", () => {
  assert.equal(utils.hasRealAdminToken({ token: "mock", role: "SYSTEM_ADMIN" }), false);
  assert.equal(utils.hasRealAdminToken({ token: "mock-admin-token", role: "SYSTEM_ADMIN" }), false);
  assert.equal(utils.hasRealAdminToken({ token: "eyJreal.jwt.sig", role: "CONSUMER" }), false);
  assert.equal(utils.hasRealAdminToken({ token: "eyJreal.jwt.sig", role: "SYSTEM_ADMIN" }), true);
});
