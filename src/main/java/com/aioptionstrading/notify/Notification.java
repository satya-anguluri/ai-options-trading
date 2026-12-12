package com.aioptionstrading.notify;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;

/**
 * One notification for one portfolio. {@code (portfolio, dedupKey)} is unique, so the same event raised
 * twice is one notification; its delivery status and attempts are kept with it.
 */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 8, updatable = false)
    private String portfolio;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private NotificationType type;

    @Column(name = "dedup_key", nullable = false, length = 120, updatable = false)
    private String dedupKey;

    @Column(nullable = false, length = 160, updatable = false)
    private String title;

    @Column(nullable = false, length = 1000, updatable = false)
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private DeliveryStatus status = DeliveryStatus.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_error", length = 300)
    private String lastError;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    protected Notification() {
    }

    public Notification(String portfolio, NotificationType type, String dedupKey, String title, String body,
            Instant createdAt) {
        this.portfolio = Objects.requireNonNull(portfolio, "portfolio");
        this.type = Objects.requireNonNull(type, "type");
        this.dedupKey = key(Objects.requireNonNull(dedupKey, "dedupKey"));
        this.title = clip(Objects.requireNonNull(title, "title"), 160);
        this.body = clip(Objects.requireNonNull(body, "body"), 1000);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    static final int MAX_KEY = 120;

    /**
     * The stored form of a dedup key. A key longer than the column keeps its first 100 characters and a
     * hash of the whole key, so the same key always maps to the same stored key and two long keys that
     * share a prefix stay distinct. Lookups use this too.
     */
    static String key(String dedupKey) {
        if (dedupKey.length() <= MAX_KEY) {
            return dedupKey;
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(dedupKey.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return dedupKey.substring(0, 100) + "#" + java.util.HexFormat.of().formatHex(digest, 0, 9);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    void delivered(Instant at) {
        attempts++;
        lastAttemptAt = at;
        status = DeliveryStatus.SENT;
        deliveredAt = at;
        lastError = null;
    }

    void failed(Instant at, String error, int maxAttempts) {
        attempts++;
        lastAttemptAt = at;
        lastError = error == null ? "Unknown error" : clip(error, 300);
        if (attempts >= maxAttempts) {
            status = DeliveryStatus.FAILED;
        }
    }

    private static String clip(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    public Long getId() {
        return id;
    }

    public String getPortfolio() {
        return portfolio;
    }

    public NotificationType getType() {
        return type;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public DeliveryStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }
}
