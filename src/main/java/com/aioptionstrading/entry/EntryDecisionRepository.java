package com.aioptionstrading.entry;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EntryDecisionRepository extends JpaRepository<EntryDecisionRecord, Long> {

    List<EntryDecisionRecord> findByAccountIdAndPlanIdOrderByIdAsc(Long accountId, Long planId);
}
