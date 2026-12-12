package com.aioptionstrading.arena;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/**
 * Daily point-in-time history.
 *
 * @param pointInTimeUniverse true when each day's universe is the membership known that day,
 *     including names later delisted; false means the results may carry survivorship bias, and the
 *     report says so
 * @param synthetic true for generated data, which is labelled as such in every report
 */
public record HistoricalDataset(String id, String version, boolean pointInTimeUniverse, boolean synthetic,
        List<MarketDay> days) {

    public HistoricalDataset {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        days = List.copyOf(days);
        for (int i = 1; i < days.size(); i++) {
            if (!days.get(i).date().isAfter(days.get(i - 1).date())) {
                throw new IllegalArgumentException("Days must be in strictly increasing date order");
            }
        }
    }

    /** SHA-256 over every day's contents, so a changed dataset gives a different run key. */
    public String fingerprint() {
        try {
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            put(d, id + "|" + version + "|" + pointInTimeUniverse + "|" + synthetic);
            for (MarketDay day : days) {
                put(d, day.date().toString());
                put(d, String.join(",", day.universe()));
                day.bars().forEach((k, b) -> put(d, k + b.open() + "/" + b.high() + "/" + b.low() + "/" + b.close()));
                day.instruments().stream().sorted(java.util.Comparator.comparing(Instrument::key))
                        .forEach(i -> put(d, i.toString()));
                day.quotes().forEach((k, q) -> put(d, k + q.bid() + "/" + q.ask()));
                day.signals().forEach(s -> put(d, s.toString()));
            }
            return HexFormat.of().formatHex(d.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void put(MessageDigest d, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        d.update((b.length + ":").getBytes(StandardCharsets.UTF_8));
        d.update(b);
    }
}
