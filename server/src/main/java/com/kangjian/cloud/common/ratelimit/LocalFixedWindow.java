package com.kangjian.cloud.common.ratelimit;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** 仅在 Redis 无法判定时计数。每个活动桶在 map 和到期队列中各占一个位置。 */
final class LocalFixedWindow {

    private static final int MAX_BUCKETS = 4096;

    private final LongSupplier elapsedMillis;
    private final Map<String, Window> windows = new HashMap<>();
    private final PriorityQueue<Window> expirations =
            new PriorityQueue<>(Comparator.comparingLong(window -> window.expiresAt));

    LocalFixedWindow() {
        long startedAt = System.nanoTime();
        this.elapsedMillis = () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
    }

    LocalFixedWindow(LongSupplier elapsedMillis) {
        this.elapsedMillis = elapsedMillis;
    }

    synchronized RateLimiter.Decision acquire(String key, int permits, long windowMs) {
        long now = elapsedMillis.getAsLong();
        while (!expirations.isEmpty() && expirations.element().expiresAt <= now) {
            windows.remove(expirations.remove().key);
        }

        Window window = windows.get(key);
        if (window == null) {
            if (windows.size() >= MAX_BUCKETS) {
                // 拒绝新增桶,避免通过淘汰活动桶来刷新已用完的配额。
                return new RateLimiter.Decision(false, -1, expirations.element().expiresAt - now,
                        RateLimiter.Source.LOCAL);
            }
            window = new Window(key, now + Math.min(windowMs, Long.MAX_VALUE - now));
            windows.put(key, window);
            expirations.add(window);
        }

        long current = ++window.current;
        boolean allowed = current <= permits;
        long retryAfterMs = allowed ? 0 : window.expiresAt - now;
        return new RateLimiter.Decision(allowed, current, retryAfterMs, RateLimiter.Source.LOCAL);
    }

    private static final class Window {

        private final String key;
        private final long expiresAt;
        private long current;

        private Window(String key, long expiresAt) {
            this.key = key;
            this.expiresAt = expiresAt;
        }
    }
}
