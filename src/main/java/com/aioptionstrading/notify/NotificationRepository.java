package com.aioptionstrading.notify;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Optional<Notification> findByPortfolioAndDedupKey(String portfolio, String dedupKey);

    List<Notification> findByPortfolioOrderByIdDesc(String portfolio);

    List<Notification> findByStatusOrderByIdAsc(DeliveryStatus status);

    /**
     * Pending notifications, locked for this transaction. A second delivery run waits for the first to
     * commit and then no longer sees the rows it sent, so no notification is delivered twice at once.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from Notification n where n.status = :status order by n.id asc")
    List<Notification> lockByStatus(@Param("status") DeliveryStatus status);

    /**
     * Inserts the notification unless one with the same portfolio and key exists. A duplicate is a no-op
     * rather than an error, so it never marks the caller's transaction for rollback.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "INSERT INTO notifications (portfolio, type, dedup_key, title, body, created_at, status, attempts)"
            + " VALUES (:portfolio, :type, :dedupKey, :title, :body, :createdAt, 'PENDING', 0)"
            + " ON DUPLICATE KEY UPDATE id = id", nativeQuery = true)
    int insertIfAbsent(@Param("portfolio") String portfolio, @Param("type") String type,
            @Param("dedupKey") String dedupKey, @Param("title") String title, @Param("body") String body,
            @Param("createdAt") Instant createdAt);

    /** Reads the current committed row, waiting for a concurrent insert of the same key to finish. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select n from Notification n where n.portfolio = :portfolio and n.dedupKey = :dedupKey")
    Optional<Notification> lockByPortfolioAndDedupKey(@Param("portfolio") String portfolio,
            @Param("dedupKey") String dedupKey);
}
