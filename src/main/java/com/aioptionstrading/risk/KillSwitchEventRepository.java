package com.aioptionstrading.risk;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KillSwitchEventRepository extends JpaRepository<KillSwitchEvent, Long> {

    Optional<KillSwitchEvent> findFirstByAccountIdOrderByIdDesc(Long accountId);

    List<KillSwitchEvent> findByAccountIdOrderByIdDesc(Long accountId);
}
