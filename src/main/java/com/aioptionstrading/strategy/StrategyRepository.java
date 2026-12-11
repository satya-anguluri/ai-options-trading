package com.aioptionstrading.strategy;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StrategyRepository extends JpaRepository<Strategy, Long> {

    List<Strategy> findByAccountIdOrderByIdAsc(Long accountId);
}
