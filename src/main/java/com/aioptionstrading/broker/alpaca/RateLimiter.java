package com.aioptionstrading.broker.alpaca;

import com.aioptionstrading.broker.Sleeper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Keeps requests under a per-minute limit with a sliding one-minute window, waiting when the
 * window is full rather than letting the broker answer 429.
 */
class RateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);

    private final int perMinute;
    private final Clock clock;
    private final Sleeper sleeper;
    private final Deque<Instant> sent = new ArrayDeque<>();

    RateLimiter(int perMinute, Clock clock, Sleeper sleeper) {
        this.perMinute = perMinute;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    /** Waits until one more request fits in the window, then counts it. */
    synchronized void acquire() throws InterruptedException {
        while (true) {
            Instant now = clock.instant();
            while (!sent.isEmpty() && !sent.peekFirst().plus(WINDOW).isAfter(now)) {
                sent.removeFirst();
            }
            if (sent.size() < perMinute) {
                sent.addLast(now);
                return;
            }
            Duration wait = Duration.between(now, sent.peekFirst().plus(WINDOW));
            sleeper.sleep(wait.isNegative() || wait.isZero() ? Duration.ofMillis(1) : wait);
        }
    }

    synchronized int inWindow() {
        return sent.size();
    }
}
