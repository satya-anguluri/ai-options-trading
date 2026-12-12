package com.aioptionstrading.notify;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.transaction.annotation.Transactional;

/**
 * Raises notifications once per event and delivers them, keeping each one's delivery status. Reads are
 * always for one portfolio, so one portfolio's notifications are never shown with another's.
 */
public class NotificationService {

    private final NotificationRepository repository;
    private final NotificationChannel channel;
    private final int maxAttempts;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, NotificationChannel channel, int maxAttempts,
            Clock clock) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be at least 1");
        }
        this.repository = Objects.requireNonNull(repository, "repository");
        this.channel = Objects.requireNonNull(channel, "channel");
        this.maxAttempts = maxAttempts;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Raises a notification unless one with the same key exists. Returns the one that is kept. Two callers
     * raising the same new key at once both get the one row: the insert is a no-op for the second, so
     * neither caller's transaction is rolled back.
     */
    @Transactional
    public Notification raise(String portfolio, NotificationType type, String dedupKey, String title, String body) {
        Notification n = new Notification(portfolio, type, dedupKey, title, body, clock.instant());
        Optional<Notification> existing = repository.findByPortfolioAndDedupKey(portfolio, n.getDedupKey());
        if (existing.isPresent()) {
            return existing.get();
        }
        repository.insertIfAbsent(n.getPortfolio(), n.getType().name(), n.getDedupKey(), n.getTitle(), n.getBody(),
                n.getCreatedAt());
        return repository.lockByPortfolioAndDedupKey(portfolio, n.getDedupKey())
                .orElseThrow(() -> new IllegalStateException("Notification " + dedupKey + " was not stored"));
    }

    /**
     * Tries every pending notification once. Returns how many were sent. The pending rows stay locked
     * until this returns, so overlapping runs never deliver the same notification twice.
     */
    @Transactional
    public int deliverPending() {
        int sent = 0;
        for (Notification n : repository.lockByStatus(DeliveryStatus.PENDING)) {
            if (n.getStatus() != DeliveryStatus.PENDING) {
                continue;
            }
            try {
                channel.deliver(n);
                n.delivered(clock.instant());
                sent++;
            } catch (RuntimeException e) {
                n.failed(clock.instant(), channel.name() + ": " + e.getMessage(), maxAttempts);
            }
            repository.save(n);
        }
        return sent;
    }

    @Transactional(readOnly = true)
    public List<Notification> forPortfolio(String portfolio) {
        return repository.findByPortfolioOrderByIdDesc(portfolio);
    }

    @Transactional
    public Notification thesisInvalidated(String portfolio, String candidateId, String reason) {
        return raise(portfolio, NotificationType.THESIS_INVALIDATED, "thesis:" + candidateId,
                "Thesis no longer holds for " + candidateId, reason);
    }
}
