package com.carbonwise.provider.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;

import java.time.Instant;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Bounded retry executor with exponential backoff, HTTP 429 Retry-After parsing,
 * auth-failure short-circuiting, and secret redaction.
 */
@Slf4j
@Component
public class ProviderRetryExecutor {

    private static final Pattern SECRET_PARAM =
            Pattern.compile("(?i)(appid|api_key|apikey|token|auth-token|key|password)=[^&\\s]+");

    public <T> T execute(
            String providerKey,
            int maxRetries,
            long baseBackoffMs,
            Supplier<T> call) {
        int attempts = Math.max(0, maxRetries) + 1;
        ProviderFetchException last = null;

        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return call.get();
            } catch (ProviderFetchException ex) {
                last = ex;
                if (!ex.isRetryable() || attempt == attempts) {
                    throw ex;
                }
            } catch (HttpStatusCodeException ex) {
                int status = ex.getStatusCode().value();
                HttpHeaders headers = ex.getResponseHeaders();
                if (status == 401 || status == 403) {
                    throw ProviderFetchException.authFailed(
                            status,
                            providerKey + " rejected credentials (HTTP " + status + ").",
                            ex);
                }
                if (status == 429) {
                    Integer remaining = parseIntHeader(headers, "X-RateLimit-Remaining");
                    Instant resetAt = parseResetHeader(headers);
                    throw ProviderFetchException.rateLimited(
                            providerKey + " rate limit exceeded (HTTP 429).",
                            remaining,
                            resetAt,
                            ex);
                }
                if (status == 404) {
                    throw ProviderFetchException.error(
                            404,
                            providerKey + " returned HTTP 404 (region or resource unavailable).",
                            false,
                            ex);
                }
                boolean retryable = status >= 500;
                last = ProviderFetchException.error(
                        status,
                        sanitize(providerKey + " returned HTTP " + status + "."),
                        retryable,
                        ex);
                if (!retryable || attempt == attempts) {
                    throw last;
                }
            } catch (ResourceAccessException ex) {
                last = ProviderFetchException.timeout(
                        providerKey + " timed out or could not be reached.",
                        ex);
                if (attempt == attempts) {
                    throw last;
                }
            } catch (Exception ex) {
                last = ProviderFetchException.error(
                        null,
                        sanitize(providerKey + " request failed: " + ex.getClass().getSimpleName()),
                        false,
                        ex);
                throw last;
            }

            if (baseBackoffMs > 0) {
                long sleepMs = baseBackoffMs * (1L << (attempt - 1));
                try {
                    Thread.sleep(Math.min(sleepMs, 5000L));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw last;
                }
            }
        }
        throw last != null ? last : ProviderFetchException.error(null, providerKey + " failed.", false, null);
    }

    public static String sanitize(String input) {
        if (input == null) return null;
        return SECRET_PARAM.matcher(input).replaceAll("$1=[REDACTED]");
    }

    private static Integer parseIntHeader(HttpHeaders headers, String name) {
        if (headers == null) return null;
        String raw = headers.getFirst(name);
        if (raw == null || raw.isBlank()) return null;
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Instant parseResetHeader(HttpHeaders headers) {
        if (headers == null) return null;
        String retryAfter = headers.getFirst("Retry-After");
        if (retryAfter != null && !retryAfter.isBlank()) {
            try {
                return Instant.now().plusSeconds(Math.max(1L, Long.parseLong(retryAfter.trim())));
            } catch (NumberFormatException ignored) {
                // Ignore HTTP-date variants safely
            }
        }
        String reset = headers.getFirst("X-RateLimit-Reset");
        if (reset != null && !reset.isBlank()) {
            try {
                return Instant.ofEpochSecond(Long.parseLong(reset.trim()));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
