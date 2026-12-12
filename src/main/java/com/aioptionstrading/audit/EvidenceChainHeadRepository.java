package com.aioptionstrading.audit;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface EvidenceChainHeadRepository extends Repository<EvidenceChainHead, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from EvidenceChainHead h where h.id = 1")
    Optional<EvidenceChainHead> lockHead();
}
