package com.aioptionstrading.notify;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Optional<Notification> findByPortfolioAndDedupKey(String portfolio, String dedupKey);

    List<Notification> findByPortfolioOrderByIdDesc(String portfolio);

    List<Notification> findByStatusOrderByIdAsc(DeliveryStatus status);
}
