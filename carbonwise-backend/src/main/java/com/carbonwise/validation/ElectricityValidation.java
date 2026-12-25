package com.carbonwise.validation;

import com.carbonwise.dto.ElectricityConsumptionDTO;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Set;

@Component
public class ElectricityValidation {

    public static final Set<String> VALID_ENTRY_TYPES = Set.of("DAILY", "MONTHLY");
    public static final Set<String> VALID_READING_SOURCES = Set.of("MANUAL", "SMART_METER", "UTILITY_BILL");
    public static final double MAX_KWH = 1_000_000.0;

    public ValidatedPeriod validateAndResolve(ElectricityConsumptionDTO dto) {
        if (dto == null) {
            throw new IllegalArgumentException("Electricity consumption payload is required");
        }
        if (dto.getEntryType() == null || dto.getEntryType().isBlank()) {
            throw new IllegalArgumentException("entryType is required (DAILY or MONTHLY)");
        }
        String entryType = dto.getEntryType().trim().toUpperCase();
        if (!VALID_ENTRY_TYPES.contains(entryType)) {
            throw new IllegalArgumentException("Invalid entryType. Allowed values: " + VALID_ENTRY_TYPES);
        }

        String readingSource = dto.getReadingSource() == null || dto.getReadingSource().isBlank()
            ? "MANUAL"
            : dto.getReadingSource().trim().toUpperCase();
        if (!VALID_READING_SOURCES.contains(readingSource)) {
            throw new IllegalArgumentException("Invalid readingSource. Allowed values: " + VALID_READING_SOURCES);
        }

        Double meter = dto.getMeterReading();
        Double prevMeter = dto.getPreviousMeterReading();
        if (meter != null && (!Double.isFinite(meter) || meter < 0.0)) {
            throw new IllegalArgumentException("meterReading must be a finite non-negative number");
        }
        if (prevMeter != null && (!Double.isFinite(prevMeter) || prevMeter < 0.0)) {
            throw new IllegalArgumentException("previousMeterReading must be a finite non-negative number");
        }
        if (meter != null && prevMeter != null && meter < prevMeter) {
            throw new IllegalArgumentException("meterReading cannot be less than previousMeterReading");
        }

        Double kwh = dto.getConsumptionKwh();
        if (kwh == null) {
            if (meter != null && prevMeter != null) {
                kwh = meter - prevMeter;
            } else {
                throw new IllegalArgumentException("consumptionKwh is required (or supply both meterReading and previousMeterReading)");
            }
        }
        if (!Double.isFinite(kwh) || kwh < 0.0 || kwh > MAX_KWH) {
            throw new IllegalArgumentException("consumptionKwh must be a finite number between 0 and 1000000");
        }

        LocalDateTime start = parseTimestamp(dto.getPeriodStart(), "periodStart");
        LocalDateTime end = parseTimestamp(dto.getPeriodEnd(), "periodEnd");
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("periodEnd must be after periodStart");
        }

        return new ValidatedPeriod(entryType, readingSource, kwh, start, end);
    }

    public LocalDateTime parseTimestamp(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException(field + " is required (ISO-8601 format)");
        }
        try {
            String normalized = raw.trim().replace("Z", "");
            return LocalDateTime.parse(normalized);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(field + " must be a valid ISO-8601 local date-time (e.g. 2026-12-25T00:00:00)");
        }
    }

    public record ValidatedPeriod(
        String entryType,
        String readingSource,
        double consumptionKwh,
        LocalDateTime periodStart,
        LocalDateTime periodEnd
    ) {}
}
