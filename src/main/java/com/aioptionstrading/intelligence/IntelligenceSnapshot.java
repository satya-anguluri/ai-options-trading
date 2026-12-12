package com.aioptionstrading.intelligence;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Everything known at {@link #takenAt()}, as evidence items. Reports are built only from a
 * snapshot, and the snapshot's hash is stored with the report, so a report can be replayed from
 * exactly what it saw and nothing learned later.
 */
public record IntelligenceSnapshot(IntelligencePhase phase, LocalDate tradingDate, Instant takenAt,
        List<EvidenceItem> items) {

    public IntelligenceSnapshot {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(tradingDate, "tradingDate");
        Objects.requireNonNull(takenAt, "takenAt");
        Map<String, EvidenceItem> byId = new LinkedHashMap<>();
        for (EvidenceItem item : items) {
            if (byId.putIfAbsent(item.id(), item) != null) {
                throw new IllegalArgumentException("Duplicate evidence id " + item.id());
            }
            Instant known = item.provenance().receivedAt();
            if (known.isAfter(takenAt)) {
                throw new IllegalArgumentException("Evidence " + item.id() + " was received after the snapshot was taken");
            }
        }
        items = items.stream().sorted(Comparator.comparing(EvidenceItem::id)).toList();
    }

    public List<EvidenceItem> forTicker(String ticker) {
        return items.stream().filter(i -> ticker.equals(i.ticker())).toList();
    }

    public List<EvidenceItem> marketWide() {
        return items.stream().filter(i -> i.ticker() == null).toList();
    }

    public EvidenceItem find(String id) {
        return items.stream().filter(i -> i.id().equals(id)).findFirst().orElse(null);
    }

    /** SHA-256 over every item's fields in id order, each length-prefixed. */
    public String sha256() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, phase.name());
            update(digest, tradingDate.toString());
            update(digest, takenAt.toString());
            for (EvidenceItem i : items) {
                update(digest, i.id());
                update(digest, i.category().name());
                update(digest, String.valueOf(i.ticker()));
                update(digest, i.summary());
                update(digest, i.provenance().provider());
                update(digest, i.provenance().endpoint());
                update(digest, String.valueOf(i.provenance().asOf()));
                update(digest, i.provenance().receivedAt().toString());
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void update(MessageDigest digest, String part) {
        byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
        digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));
        digest.update(bytes);
    }
}
