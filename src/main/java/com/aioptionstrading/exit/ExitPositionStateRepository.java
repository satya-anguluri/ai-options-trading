package com.aioptionstrading.exit;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ExitPositionStateRepository extends JpaRepository<ExitPositionState, ExitPositionState.Key> {
}
