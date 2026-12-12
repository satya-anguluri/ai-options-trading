package com.aioptionstrading.paper;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaperLedgerRepository extends JpaRepository<PaperLedgerRecord, Long> {

    boolean existsByPortfolioAndKindAndRef(String portfolio, LedgerEntry.Kind kind, String ref);

    List<PaperLedgerRecord> findByPortfolioOrderByIdAsc(String portfolio);
}
