package com.aioptionstrading.notify;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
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

    /** Raises a notification unless one with the same key exists. Returns the one that is kept. */
    @Transactional
    public Notification raise(String portfolio, NotificationType type, String dedupKey, String title, String body) {
        Optional<Notification> existing = repository.findByPortfolioAndDedupKey(portfolio, dedupKey);
        if (existing.isPresent()) {
            return existing.get();
        }
        try {
            return repository.saveAndFlush(new Notification(portfolio, type, dedupKey, title, body, clock.instant()));
        } catch (DataIntegrityViolationException e) {
            return repository.findByPortfolioAndDedupKey(portfolio, dedupKey).orElseThrow(() -> e);
        }
    }

    /** Tries every pending notification once. Returns how many were sent. */
    @Transactional
    public int deliverPending() {
        int sent = 0;
        for (Notification n : repository.findByStatusOrderByIdAsc(DeliveryStatus.PENDING)) {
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
