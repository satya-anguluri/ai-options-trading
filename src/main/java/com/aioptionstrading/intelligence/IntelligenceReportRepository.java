package com.aioptionstrading.intelligence;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Append and read only. */
public interface IntelligenceReportRepository extends Repository<IntelligenceReportRecord, Long> {

    IntelligenceReportRecord save(IntelligenceReportRecord record);

    Optional<IntelligenceReportRecord> findById(Long id);

    Optional<IntelligenceReportRecord> findFirstByTradingDateAndPhaseOrderByIdDesc(LocalDate tradingDate,
            IntelligencePhase phase);
}
