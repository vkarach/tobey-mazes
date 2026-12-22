package sk.tuke.gamestudio.server.account;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Component
@Profile("server")
public class RateLimiter {
    private static final int CLEANUP_THRESHOLD = 10_000;

    private record Window(int count, long endsAt) {}

    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;

    public RateLimiter() {
        this(Clock.systemUTC());
    }

    RateLimiter(Clock clock) {
        this.clock = clock;
    }

    public synchronized boolean tryAcquire(String key, int limit, Duration period) {
        long now = clock.millis();
        if (windows.size() >= CLEANUP_THRESHOLD) {
            windows.values().removeIf(window -> window.endsAt() <= now);
        }
        Window window = windows.get(key);
        if (window == null || window.endsAt() <= now) {
            windows.put(key, new Window(1, now + period.toMillis()));
            return true;
        }
        if (window.count() >= limit) return false;
        windows.put(key, new Window(window.count() + 1, window.endsAt()));
        return true;
    }

    public synchronized void release(String key) {
        windows.computeIfPresent(key, (k, window) ->
                window.count() <= 1 ? null : new Window(window.count() - 1, window.endsAt()));
    }

    public synchronized void reset(String key) {
        windows.remove(key);
    }
}
