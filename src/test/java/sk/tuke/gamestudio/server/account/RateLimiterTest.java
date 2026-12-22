package sk.tuke.gamestudio.server.account;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class RateLimiterTest {
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private Instant now = Instant.EPOCH;
    private final RateLimiter limiter = new RateLimiter(new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    });

    @Test
    void refusesAboveTheLimitUntilTheWindowEnds() {
        assertTrue(limiter.tryAcquire("a", 2, MINUTE));
        assertTrue(limiter.tryAcquire("a", 2, MINUTE));
        assertFalse(limiter.tryAcquire("a", 2, MINUTE));
        assertTrue(limiter.tryAcquire("b", 2, MINUTE));

        now = now.plus(MINUTE);
        assertTrue(limiter.tryAcquire("a", 2, MINUTE));
    }

    @Test
    void releaseAndResetGiveQuotaBack() {
        limiter.tryAcquire("a", 1, MINUTE);
        limiter.release("a");
        assertTrue(limiter.tryAcquire("a", 1, MINUTE));
        assertFalse(limiter.tryAcquire("a", 1, MINUTE));

        limiter.reset("a");
        assertTrue(limiter.tryAcquire("a", 1, MINUTE));
    }
}
