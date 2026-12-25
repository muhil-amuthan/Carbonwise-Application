/* Pure helpers for CarbonWise External Data Providers UI (browser + Node testable). */
(function (root, factory) {
  const api = factory();
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
  root.CarbonWiseProviderUtils = api;
})(typeof globalThis !== "undefined" ? globalThis : window, function () {
  const CLASSIFICATION_LABELS = {
    MEASURED: "Live / Measured",
    ESTIMATED: "Estimated",
    PREDICTED: "Predicted",
    FORECAST: "Forecast",
    UNAVAILABLE: "Unavailable"
  };

  function classifyBadge(classification, stale) {
    const upper = String(classification || "UNAVAILABLE").toUpperCase();
    if (stale) return { label: (CLASSIFICATION_LABELS[upper] || upper) + " (Stale)", tone: "warn" };
    if (upper === "MEASURED") return { label: CLASSIFICATION_LABELS.MEASURED, tone: "ok" };
    if (upper === "ESTIMATED" || upper === "PREDICTED" || upper === "FORECAST") {
      return { label: CLASSIFICATION_LABELS[upper], tone: "info" };
    }
    return { label: CLASSIFICATION_LABELS.UNAVAILABLE, tone: "err" };
  }

  function healthBadge(status) {
    const upper = String(status || "UNKNOWN").toUpperCase();
    if (upper === "HEALTHY") return { label: "HEALTHY", tone: "ok" };
    if (upper === "DEGRADED") return { label: "DEGRADED", tone: "warn" };
    if (upper === "DISABLED") return { label: "DISABLED", tone: "muted" };
    if (upper === "UNCONFIGURED") return { label: "UNCONFIGURED", tone: "warn" };
    return { label: upper, tone: "err" };
  }

  function formatMetric(value, unit, digits = 1) {
    if (typeof value !== "number" || !Number.isFinite(value)) return "Unavailable";
    return `${value.toFixed(digits)}${unit ? " " + unit : ""}`;
  }

  function formatUtc(iso) {
    if (!iso) return "Not available";
    const d = new Date(iso);
    if (Number.isNaN(d.getTime())) return String(iso);
    return d.toISOString().replace("T", " ").slice(0, 19) + " UTC";
  }

  function hasRealAdminToken(user) {
    if (!user || !user.token) return false;
    const tok = String(user.token);
    if (tok === "mock" || tok.startsWith("mock-")) return false;
    return String(user.role || "").toUpperCase() === "SYSTEM_ADMIN";
  }

  return {
    classifyBadge,
    healthBadge,
    formatMetric,
    formatUtc,
    hasRealAdminToken
  };
});
