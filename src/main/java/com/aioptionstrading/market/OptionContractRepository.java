package com.aioptionstrading.market;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OptionContractRepository extends JpaRepository<OptionContract, Long> {
}
