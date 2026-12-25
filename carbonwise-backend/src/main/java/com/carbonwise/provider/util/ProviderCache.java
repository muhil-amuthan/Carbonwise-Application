package com.carbonwise.provider.util;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class ProviderCache {

    public record Entry<T>(T value, Instant storedAt, long ttlSeconds, long staleAfterSeconds) {
        public boolean isFresh(Instant now) {
            return now.isBefore(storedAt.plusSeconds(Math.max(1L, ttlSeconds)));
        }

        public boolean isStale(Instant now) {
            return now.isAfter(storedAt.plusSeconds(Math.max(ttlSeconds, staleAfterSeconds)));
        }
    }

    private final ConcurrentHashMap<String, Entry<?>> entries = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    public <T> Optional<Entry<T>> getFresh(String key) {
        Entry<?> raw = entries.get(key);
        if (raw == null) return Optional.empty();
        if (raw.isFresh(Instant.now())) {
            return Optional.of((Entry<T>) raw);
        }
        return Optional.empty();
    }

    @SuppressWarnings("unchecked")
    public <T> Optional<Entry<T>> getAny(String key) {
        Entry<?> raw = entries.get(key);
        if (raw == null) return Optional.empty();
        return Optional.of((Entry<T>) raw);
    }

    public <T> void put(String key, T value, long ttlSeconds, long staleAfterSeconds) {
        entries.put(key, new Entry<>(value, Instant.now(), ttlSeconds, staleAfterSeconds));
    }

    public void invalidatePrefix(String prefix) {
        entries.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public void clear() {
        entries.clear();
    }
}
