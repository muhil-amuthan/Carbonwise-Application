package com.carbonwise.provider.util;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight per-key sliding-window rate limiter protecting external API endpoints.
 */
@Component
public class ProviderRateLimiter {

    private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    public boolean allow(String key, int maxPerMinute) {
        if (maxPerMinute <= 0) return true;
        long now = System.currentTimeMillis();
        long cutoff = now - 60_000L;
        Deque<Long> deque = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && deque.peekFirst() < cutoff) {
                deque.pollFirst();
            }
            if (deque.size() >= maxPerMinute) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }
}
