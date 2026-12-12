package com.aioptionstrading.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The single row that holds the newest hash; locking it keeps the chain one line, even across instances. */
@Entity
@Table(name = "evidence_chain_head")
public class EvidenceChainHead {

    @Id
    private Long id;

    @Column(name = "last_hash", nullable = false, length = 64)
    private String lastHash;

    @Column(name = "entries", nullable = false)
    private long entries;

    protected EvidenceChainHead() {
    }

    String lastHash() {
        return lastHash;
    }

    long entries() {
        return entries;
    }

    void advance(String hash) {
        this.lastHash = hash;
        this.entries++;
    }
}
