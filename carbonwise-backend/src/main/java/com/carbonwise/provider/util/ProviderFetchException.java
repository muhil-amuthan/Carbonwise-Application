package com.carbonwise.provider.util;

import lombok.Getter;

import java.time.Instant;

@Getter
public class ProviderFetchException extends RuntimeException {
    private final String healthStatus; // AUTH_FAILED | RATE_LIMITED | TIMEOUT | ERROR | UNCONFIGURED
    private final Integer httpStatus;
    private final Integer rateLimitRemaining;
    private final Instant rateLimitResetAt;
    private final boolean retryable;

    public ProviderFetchException(
            String healthStatus,
            Integer httpStatus,
            String safeMessage,
            boolean retryable,
            Integer rateLimitRemaining,
            Instant rateLimitResetAt,
            Throwable cause) {
        super(safeMessage, cause);
        this.healthStatus = healthStatus;
        this.httpStatus = httpStatus;
        this.retryable = retryable;
        this.rateLimitRemaining = rateLimitRemaining;
        this.rateLimitResetAt = rateLimitResetAt;
    }

    public static ProviderFetchException unconfigured(String message) {
        return new ProviderFetchException("UNCONFIGURED", null, message, false, null, null, null);
    }

    public static ProviderFetchException authFailed(int httpStatus, String message, Throwable cause) {
        return new ProviderFetchException("AUTH_FAILED", httpStatus, message, false, null, null, cause);
    }

    public static ProviderFetchException rateLimited(
            String message, Integer remaining, Instant resetAt, Throwable cause) {
        return new ProviderFetchException("RATE_LIMITED", 429, message, false, remaining, resetAt, cause);
    }

    public static ProviderFetchException timeout(String message, Throwable cause) {
        return new ProviderFetchException("TIMEOUT", null, message, true, null, null, cause);
    }

    public static ProviderFetchException error(Integer httpStatus, String message, boolean retryable, Throwable cause) {
        return new ProviderFetchException("ERROR", httpStatus, message, retryable, null, null, cause);
    }
}
