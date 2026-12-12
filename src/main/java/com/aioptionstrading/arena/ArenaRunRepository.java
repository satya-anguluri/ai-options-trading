package com.aioptionstrading.arena;

import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Append and read only. */
public interface ArenaRunRepository extends Repository<ArenaRun, Long> {

    ArenaRun save(ArenaRun run);

    Optional<ArenaRun> findByRunKey(String runKey);
}
