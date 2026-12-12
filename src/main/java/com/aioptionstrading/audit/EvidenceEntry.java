package com.aioptionstrading.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * One append-only piece of evidence. Nothing is ever updated or deleted: a mistake is fixed by a
 * {@link EvidenceKind#CORRECTION} entry that points at the one it corrects. Each entry's hash covers
 * the previous entry's hash, so changing or removing any stored entry breaks the chain.
 */
@Entity
@Table(name = "evidence_entries")
public class EvidenceEntry {

    /** The entry's position in the chain, starting at 1; assigned under the chain-head lock. */
    @Id
    private Long id;

    @Column(name = "account_id", updatable = false)
    private Long accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private EvidenceKind kind;

    @Column(name = "subject_type", nullable = false, updatable = false, length = 40)
    private String subjectType;

    @Column(name = "subject_ref", nullable = false, updatable = false, length = 120)
    private String subjectRef;

    @Column(name = "payload_json", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @Column(name = "redacted_paths", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String redactedPaths;

    @Column(name = "corrects_entry_id", updatable = false)
    private Long correctsEntryId;

    @Column(name = "recorded_by", nullable = false, updatable = false, length = 80)
    private String recordedBy;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @Column(name = "previous_hash", nullable = false, updatable = false, length = 64)
    private String previousHash;

    @Column(name = "entry_hash", nullable = false, updatable = false, unique = true, length = 64)
    private String entryHash;

    protected EvidenceEntry() {
    }

    EvidenceEntry(long id, Long accountId, EvidenceKind kind, String subjectType, String subjectRef, String payloadJson,
            String redactedPaths, Long correctsEntryId, String recordedBy, Instant recordedAt, String previousHash) {
        this.id = id;
        this.accountId = accountId;
        this.kind = kind;
        this.subjectType = subjectType;
        this.subjectRef = subjectRef;
        this.payloadJson = payloadJson;
        this.redactedPaths = redactedPaths;
        this.correctsEntryId = correctsEntryId;
        this.recordedBy = recordedBy;
        this.recordedAt = recordedAt;
        this.previousHash = previousHash;
        this.entryHash = computeHash();
    }

    /** The hash this entry should have, from its stored fields. */
    public String computeHash() {
        // Covers the id and the full stored (microsecond) time, so neither can be changed unnoticed.
        return EvidenceHash.of(previousHash, String.valueOf(id), String.valueOf(accountId), kind.name(), subjectType,
                subjectRef, payloadJson, redactedPaths, String.valueOf(correctsEntryId), recordedBy,
                recordedAt.getEpochSecond() + "." + String.format("%09d", recordedAt.getNano()));
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public EvidenceKind getKind() {
        return kind;
    }

    public String getSubjectType() {
        return subjectType;
    }

    public String getSubjectRef() {
        return subjectRef;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public String getRedactedPaths() {
        return redactedPaths;
    }

    public Long getCorrectsEntryId() {
        return correctsEntryId;
    }

    public String getRecordedBy() {
        return recordedBy;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public String getPreviousHash() {
        return previousHash;
    }

    public String getEntryHash() {
        return entryHash;
    }
}
