package com.aioptionstrading.order;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FillRepository extends JpaRepository<Fill, Long> {

    List<Fill> findByAccountIdAndOrderIdOrderByFilledAtAsc(Long accountId, Long orderId);
}
