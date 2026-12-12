package com.aioptionstrading.exit;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExitDecisionRepository extends JpaRepository<ExitDecisionRecord, Long> {

    Optional<ExitDecisionRecord> findByOpenPositionKey(String openPositionKey);

    Optional<ExitDecisionRecord> findByIdAndAccountId(Long id, Long accountId);

    List<ExitDecisionRecord> findByAccountIdAndPositionKeyOrderByIdAsc(Long accountId, String positionKey);
}
