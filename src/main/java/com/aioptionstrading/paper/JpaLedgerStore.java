package com.aioptionstrading.paper;

import java.util.List;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Keeps the ledger in the database, so a portfolio's record survives restarts. A unique key on
 * portfolio, kind and ref backs the duplicate check when two writers race.
 */
@Component
public class JpaLedgerStore implements LedgerStore {

    private final PaperLedgerRepository repository;

    public JpaLedgerStore(PaperLedgerRepository repository) {
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    @Override
    public boolean append(LedgerEntry entry) {
        if (repository.existsByPortfolioAndKindAndRef(entry.portfolio(), entry.kind(), entry.ref())) {
            return false;
        }
        try {
            repository.saveAndFlush(new PaperLedgerRecord(entry));
            return true;
        } catch (DataIntegrityViolationException e) {
            return false;
        }
    }

    @Override
    public List<LedgerEntry> entries(String portfolio) {
        return repository.findByPortfolioOrderByIdAsc(portfolio).stream().map(PaperLedgerRecord::toEntry).toList();
    }
}
