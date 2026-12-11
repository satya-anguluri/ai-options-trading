package com.aioptionstrading.order;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TradeOrderRepository extends JpaRepository<TradeOrder, Long> {

    @EntityGraph(attributePaths = "legs")
    List<TradeOrder> findByAccountIdOrderByCreatedAtDesc(Long accountId);

    Optional<TradeOrder> findByClientOrderId(String clientOrderId);
}
