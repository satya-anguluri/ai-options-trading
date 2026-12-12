package com.aioptionstrading.research;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ExperimentRepository extends JpaRepository<ExperimentRecord, Long> {

    List<ExperimentRecord> findByExperimentKeyOrderByIdAsc(String experimentKey);
}
