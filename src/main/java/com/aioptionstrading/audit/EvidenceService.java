package com.aioptionstrading.audit;

import com.aioptionstrading.common.NotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records evidence: data snapshots, prompts and model versions, strategy and policy versions,
 * approvals, risk and governance decisions, broker requests and fills. Payloads are redacted before
 * they are stored. Entries are only ever appended; corrections are new entries.
 */
@Service
public class EvidenceService {

    private final EvidenceRepository entries;
    private final EvidenceChainHeadRepository head;
    private final Redactor redactor;
    private final ObjectMapper json;
    private final Clock clock;
    private final EntityManager em;

    public EvidenceService(EvidenceRepository entries, EvidenceChainHeadRepository head, ObjectMapper json,
            Clock clock, EntityManager em) {
        this.em = em;
        this.entries = entries;
        this.head = head;
        this.json = json.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
        this.redactor = new Redactor(this.json);
        this.clock = clock;
    }

    /**
     * Appends one entry. Joins the caller's transaction when there is one, so the evidence and the
     * change it describes are committed together or not at all.
     */
    @Transactional(propagation = Propagation.REQUIRED)
    public EvidenceEntry record(EvidenceKind kind, Long accountId, String subjectType, String subjectRef,
            Object payload, String recordedBy) {
        return append(kind, accountId, subjectType, subjectRef, payload, null, recordedBy);
    }

    /** Appends a correction to an earlier entry; the earlier entry is left exactly as it was. */
    @Transactional
    public EvidenceEntry correct(long entryId, Object correctedPayload, String reason, String recordedBy) {
        EvidenceEntry original = entries.findById(entryId)
                .orElseThrow(() -> new NotFoundException("Evidence entry " + entryId + " not found"));
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A correction needs a reason");
        }
        record Correction(String reason, String correctsKind, Object corrected) {
        }
        return append(EvidenceKind.CORRECTION, original.getAccountId(), original.getSubjectType(),
                original.getSubjectRef(), new Correction(reason, original.getKind().name(), correctedPayload), entryId,
                recordedBy);
    }

    @Transactional(readOnly = true)
    public List<EvidenceEntry> history(String subjectType, String subjectRef) {
        return entries.findBySubjectTypeAndSubjectRefOrderByIdAsc(subjectType, subjectRef);
    }

    @Transactional(readOnly = true)
    public List<EvidenceEntry> corrections(long entryId) {
        return entries.findByCorrectsEntryIdOrderByIdAsc(entryId);
    }

    /** The result of walking the chain from the start. */
    public record Verification(boolean intact, long checked, Long firstBrokenId, String problem) {
    }

    /**
     * Recomputes every hash and link. Any edited, removed or reordered entry is reported.
     *
     * <p>Writable on purpose: it locks the chain head first, which MySQL refuses in a read-only
     * transaction. Holding that lock before reading any entry means no append can land between the
     * scan and the head comparison. Entries are detached page by page so memory stays bounded.
     */
    @Transactional
    public Verification verify() {
        EvidenceChainHead h = head.lockHead().orElseThrow();
        String headHash = h.lastHash();
        long headEntries = h.entries();
        String previous = EvidenceHash.GENESIS;
        long checked = 0;
        long after = 0;
        while (true) {
            List<EvidenceEntry> page = entries.findByIdGreaterThanOrderByIdAsc(after, PageRequest.of(0, 500));
            if (page.isEmpty()) {
                break;
            }
            for (EvidenceEntry e : page) {
                if (!e.getPreviousHash().equals(previous)) {
                    return new Verification(false, checked, e.getId(), "Entry " + e.getId()
                            + " does not follow the entry before it; one was changed or removed");
                }
                if (!e.computeHash().equals(e.getEntryHash())) {
                    return new Verification(false, checked, e.getId(), "Entry " + e.getId()
                            + " was changed after it was recorded");
                }
                if (e.getId() != checked + 1) {
                    return new Verification(false, checked, e.getId(), "Entry " + e.getId()
                            + " is out of sequence");
                }
                previous = e.getEntryHash();
                after = e.getId();
                checked++;
            }
            page.forEach(em::detach);
        }
        if (!headHash.equals(previous) || headEntries != checked) {
            return new Verification(false, checked, null, "The newest entries were removed");
        }
        return new Verification(true, checked, null, null);
    }

    private EvidenceEntry append(EvidenceKind kind, Long accountId, String subjectType, String subjectRef,
            Object payload, Long corrects, String by) {
        Objects.requireNonNull(kind, "kind");
        require(subjectType, "subjectType", 40);
        require(subjectRef, "subjectRef", 120);
        require(by, "recordedBy", 80);
        Redactor.Result redacted = redactor.redact(payload);
        String payloadJson;
        String paths;
        try {
            payloadJson = json.writeValueAsString(redacted.payload());
            paths = json.writeValueAsString(redacted.redactedPaths());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Evidence payload cannot be written as JSON", e);
        }
        EvidenceChainHead h = head.lockHead()
                .orElseThrow(() -> new IllegalStateException("Evidence chain head is missing"));
        // The head lock serialises appends, so the next position is free; the column keeps micros.
        EvidenceEntry entry = new EvidenceEntry(h.entries() + 1, accountId, kind, subjectType, subjectRef,
                payloadJson, paths, corrects, by, clock.instant().truncatedTo(ChronoUnit.MICROS), h.lastHash());
        em.persist(entry);
        h.advance(entry.getEntryHash());
        return entry;
    }

    private static void require(String value, String name, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new IllegalArgumentException(name + " must be 1 to " + max + " characters");
        }
    }
}
