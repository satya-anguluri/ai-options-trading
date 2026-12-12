package com.aioptionstrading.entry;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EntryPlanRepository extends JpaRepository<EntryPlanRecord, Long> {

    Optional<EntryPlanRecord> findByAccountIdAndPositionKey(Long accountId, String positionKey);
}
