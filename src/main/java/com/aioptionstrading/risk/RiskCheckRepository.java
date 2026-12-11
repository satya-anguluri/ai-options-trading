package com.aioptionstrading.risk;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RiskCheckRepository extends JpaRepository<RiskCheck, Long> {

    List<RiskCheck> findTop50ByAccountIdOrderByCheckedAtDescIdDesc(Long accountId);
}
