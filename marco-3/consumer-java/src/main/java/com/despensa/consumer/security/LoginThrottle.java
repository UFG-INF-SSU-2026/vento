package com.despensa.consumer.security;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Limits password guessing: after too many failures from one address, logins from it are refused
 * for a while, even with the right password.
 */
@Component
public class LoginThrottle {

    private static final int MAX_FAILURES = 5;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Duration LOCK = Duration.ofMinutes(15);

    private static final class Attempts {
        int failures;
        Instant windowStart;
        Instant lockedUntil;
    }

    private final Map<String, Attempts> byAddress = new HashMap<>();

    /** Seconds until the address may try again, or 0 when it is not locked. */
    public synchronized long secondsLocked(String address) {
        Attempts attempts = byAddress.get(address);
        if (attempts == null || attempts.lockedUntil == null) return 0;
        long remaining = Duration.between(Instant.now(), attempts.lockedUntil).getSeconds();
        if (remaining <= 0) {
            byAddress.remove(address);
            return 0;
        }
        return remaining;
    }

    public synchronized void recordFailure(String address) {
        Instant now = Instant.now();
        Attempts attempts = byAddress.computeIfAbsent(address, a -> new Attempts());
        if (attempts.windowStart == null || attempts.windowStart.plus(WINDOW).isBefore(now)) {
            attempts.windowStart = now;
            attempts.failures = 0;
        }
        attempts.failures++;
        if (attempts.failures >= MAX_FAILURES) attempts.lockedUntil = now.plus(LOCK);
    }

    public synchronized void recordSuccess(String address) {
        byAddress.remove(address);
    }
}
