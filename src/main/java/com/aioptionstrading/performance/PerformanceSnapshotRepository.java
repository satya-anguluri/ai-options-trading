package com.aioptionstrading.performance;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PerformanceSnapshotRepository extends JpaRepository<PerformanceSnapshot, Long> {

    List<PerformanceSnapshot> findByAccountIdAndPeriodTypeOrderByPeriodStartAsc(Long accountId, PeriodType periodType);
}
