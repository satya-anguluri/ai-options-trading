package com.aioptionstrading.paper;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;

/** A stored {@link LedgerEntry}. Rows are never updated. */
@Entity
@Table(name = "paper_ledger_entries")
public class PaperLedgerRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 8, updatable = false)
    private String portfolio;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private LedgerEntry.Kind kind;

    @Column(nullable = false, length = 80, updatable = false)
    private String ref;

    @Column(length = 32, updatable = false)
    private String contract;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Column(precision = 19, scale = 4, updatable = false)
    private BigDecimal price;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(length = 300, updatable = false)
    private String note;

    protected PaperLedgerRecord() {
    }

    PaperLedgerRecord(LedgerEntry e) {
        this.portfolio = e.portfolio();
        this.recordedAt = e.at();
        this.kind = e.kind();
        this.ref = e.ref();
        this.contract = e.contract();
        this.quantity = e.quantity();
        this.price = e.price();
        this.amount = e.amount();
        this.note = e.note() == null || e.note().length() <= 300 ? e.note() : e.note().substring(0, 300);
    }

    LedgerEntry toEntry() {
        return new LedgerEntry(portfolio, recordedAt, kind, ref, contract, quantity, price, amount, note);
    }

    public Long getId() {
        return id;
    }
}
