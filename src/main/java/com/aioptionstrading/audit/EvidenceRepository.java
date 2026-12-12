package com.aioptionstrading.audit;

import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** Append and read only: no update or delete methods are exposed. */
public interface EvidenceRepository extends Repository<EvidenceEntry, Long> {

    EvidenceEntry save(EvidenceEntry entry);

    Optional<EvidenceEntry> findById(Long id);

    List<EvidenceEntry> findBySubjectTypeAndSubjectRefOrderByIdAsc(String subjectType, String subjectRef);

    List<EvidenceEntry> findByCorrectsEntryIdOrderByIdAsc(Long correctsEntryId);

    List<EvidenceEntry> findByIdGreaterThanOrderByIdAsc(Long afterId, Pageable page);

    long count();
}
