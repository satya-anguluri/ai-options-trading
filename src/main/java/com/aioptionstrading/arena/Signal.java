package com.aioptionstrading.arena;

/**
 * A provider's read for one underlying on one day, as it was published that day.
 *
 * @param source who published it, for example {@code whales}
 * @param direction +1 bullish, -1 bearish, 0 neutral
 * @param strength 0 to 1
 */
public record Signal(String source, String underlying, int direction, double strength) {

    public Signal {
        if (direction < -1 || direction > 1 || strength < 0 || strength > 1) {
            throw new IllegalArgumentException("Bad signal for " + underlying);
        }
    }
}
