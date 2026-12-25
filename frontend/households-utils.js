/* Shared pure helpers for CarbonWise Household & Electricity web UI (browser + Node testable). */
(function (root, factory) {
  const api = factory();
  if (typeof module !== "undefined" && module.exports) {
    module.exports = api;
  }
  root.CarbonWiseHouseholdUtils = api;
})(typeof globalThis !== "undefined" ? globalThis : window, function () {
  const FORMULA = "Emissions (kgCO2e) = Consumption (kWh) * Carbon intensity (gCO2e/kWh) / 1000";

  function resolveGridRegion(latitude, longitude, country) {
    if (typeof latitude === "number" && Number.isFinite(latitude) &&
        typeof longitude === "number" && Number.isFinite(longitude)) {
      if (latitude >= 6.5 && latitude <= 37.5 && longitude >= 68.0 && longitude <= 97.5) {
        return "IN_NATIONAL_GRID_PROXY";
      }
      return "UNSUPPORTED";
    }
    if (typeof country === "string" && country.trim().toLowerCase() === "india") {
      return "IN_NATIONAL_GRID_PROXY";
    }
    return "UNSUPPORTED";
  }

  function validateHouseholdInput(input) {
    const errors = [];
    if (!input || !String(input.name || "").trim()) {
      errors.push("Household name is required.");
    }
    const hasLat = input && input.latitude !== "" && input.latitude !== null && input.latitude !== undefined;
    const hasLng = input && input.longitude !== "" && input.longitude !== null && input.longitude !== undefined;
    if (hasLat !== hasLng) {
      errors.push("Provide both latitude and longitude together.");
    }
    if (hasLat && hasLng) {
      const lat = Number(input.latitude);
      const lng = Number(input.longitude);
      if (!Number.isFinite(lat) || lat < -90 || lat > 90) {
        errors.push("Latitude must be between -90 and 90.");
      }
      if (!Number.isFinite(lng) || lng < -180 || lng > 180) {
        errors.push("Longitude must be between -180 and 180.");
      }
    }
    if (input && input.occupants !== "" && input.occupants !== null && input.occupants !== undefined) {
      const occ = Number(input.occupants);
      if (!Number.isInteger(occ) || occ <= 0) {
        errors.push("Occupants must be a positive whole number.");
      }
    }
    return errors;
  }

  function validateElectricityInput(input) {
    const errors = [];
    const entryType = String((input && input.entryType) || "").toUpperCase();
    if (entryType !== "DAILY" && entryType !== "MONTHLY") {
      errors.push("Entry type must be DAILY or MONTHLY.");
    }
    const hasKwh = input && input.consumptionKwh !== "" && input.consumptionKwh !== null && input.consumptionKwh !== undefined;
    const hasPrev = input && input.previousMeterReading !== "" && input.previousMeterReading !== null && input.previousMeterReading !== undefined;
    const hasCurr = input && input.meterReading !== "" && input.meterReading !== null && input.meterReading !== undefined;
    if (hasPrev && hasCurr) {
      const prev = Number(input.previousMeterReading);
      const curr = Number(input.meterReading);
      if (!Number.isFinite(prev) || prev < 0 || !Number.isFinite(curr) || curr < 0) {
        errors.push("Meter readings must be finite non-negative numbers.");
      } else if (curr < prev) {
        errors.push("Current meter reading cannot be less than previous reading.");
      }
    }
    if (!hasKwh && !(hasPrev && hasCurr)) {
      errors.push("Enter consumption (kWh) or both previous and current meter readings.");
    }
    if (hasKwh) {
      const kwh = Number(input.consumptionKwh);
      if (!Number.isFinite(kwh) || kwh < 0 || kwh > 1000000) {
        errors.push("Consumption (kWh) must be between 0 and 1,000,000.");
      }
    }
    if (!input || !input.periodStart || !input.periodEnd) {
      errors.push("Period start and end timestamps are required.");
    } else if (new Date(input.periodEnd).getTime() <= new Date(input.periodStart).getTime()) {
      errors.push("Period end must be after period start.");
    }
    return errors;
  }

  function calculateEmissionsKg(kwh, intensityGco2ePerKwh) {
    const c = Number(kwh);
    const i = Number(intensityGco2ePerKwh);
    if (!Number.isFinite(c) || c < 0 || !Number.isFinite(i) || i < 0) {
      return null;
    }
    return Math.round(((c * i) / 1000) * 10000) / 10000;
  }

  function classifyBadgeClass(classification) {
    switch (String(classification || "").toUpperCase()) {
      case "MEASURED": return "clean";
      case "ESTIMATED": return "yellow";
      case "PREDICTED": return "cyan";
      default: return "red";
    }
  }

  return {
    FORMULA,
    resolveGridRegion,
    validateHouseholdInput,
    validateElectricityInput,
    calculateEmissionsKg,
    classifyBadgeClass,
  };
});
