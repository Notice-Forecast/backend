package com.nf.noticeforecast.global.ratelimit;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

public class FixedWindowRateLimiter {

    private static final long WINDOW_MILLIS = 60_000;

    private final Clock clock;
    private final int limit;
    private final Map<String, Integer> counts = new HashMap<>();
    private long currentWindow = -1;

    public FixedWindowRateLimiter(Clock clock, int limit) {
        this.clock = clock;
        this.limit = limit;
    }

    public synchronized boolean tryAcquire(String key) {
        long window = clock.millis() / WINDOW_MILLIS;
        if (window != currentWindow) {
            counts.clear();
            currentWindow = window;
        }
        return counts.merge(key, 1, Integer::sum) <= limit;
    }

    /**
     * 마지막으로 센 창이 끝날 때까지 남은 초. 올림해서 최소 1초다.
     * 막힌 직후 분이 바뀌어도 60초로 잘못 알리지 않도록 지금 시각이 아니라 센 창을 기준으로 잰다.
     */
    public synchronized long secondsUntilReset() {
        long window = currentWindow >= 0 ? currentWindow : clock.millis() / WINDOW_MILLIS;
        long remainingMillis = (window + 1) * WINDOW_MILLIS - clock.millis();
        return Math.max(1, (remainingMillis + 999) / 1000);
    }
}
