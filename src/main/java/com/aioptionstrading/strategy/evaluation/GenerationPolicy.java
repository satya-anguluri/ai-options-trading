package com.aioptionstrading.strategy.evaluation;

/**
 * Which expirations candidate generation may use. The primary expiry is the one in
 * [{@code minDays}, {@code maxDays}] closest to {@code preferredDays}; calendars and diagonals buy
 * a later expiry at least {@code calendarGapDays} after it; LEAPS need at least {@code leapsMinDays}.
 */
public record GenerationPolicy(int minDays, int maxDays, int preferredDays, int calendarGapDays, int leapsMinDays) {

    public GenerationPolicy {
        if (minDays <= 0 || maxDays < minDays || preferredDays < minDays || preferredDays > maxDays) {
            throw new IllegalArgumentException("Invalid expiry window");
        }
        if (calendarGapDays <= 0) {
            throw new IllegalArgumentException("calendarGapDays must be positive");
        }
        if (leapsMinDays <= maxDays) {
            throw new IllegalArgumentException("leapsMinDays must be beyond maxDays, so a LEAPS outlives any short leg");
        }
    }

    public static GenerationPolicy defaults() {
        return new GenerationPolicy(30, 120, 75, 21, 270);
    }
}
