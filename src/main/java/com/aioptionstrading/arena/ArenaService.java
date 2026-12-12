package com.aioptionstrading.arena;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/**
 * Runs the arena and stores each run under its key. Asking again with the same dataset and
 * settings returns the stored run, so a result can always be reproduced and is never silently
 * replaced.
 */
@Service
public class ArenaService {

    private final ArenaRunRepository runs;
    private final ObjectMapper json;
    private final Clock clock;
    private final StrategyArena arena = new StrategyArena();

    public ArenaService(ArenaRunRepository runs, ObjectMapper json, Clock clock) {
        this.runs = runs;
        this.json = json;
        this.clock = clock;
    }

    /**
     * Not one transaction on purpose: the simulation runs outside any transaction, and the insert
     * commits on its own. If another request stored the same run first, the unique run key refuses
     * this insert and the stored run is read back and returned instead.
     */
    public ArenaReport run(HistoricalDataset data, ArenaConfig config) {
        String key = StrategyArena.runKey(data, config);
        Optional<ArenaRun> stored = runs.findByRunKey(key);
        if (stored.isPresent()) {
            return read(stored.get().getReportJson());
        }
        ArenaReport report = arena.run(data, config, clock.instant());
        String body;
        try {
            body = json.writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store arena run", e);
        }
        try {
            runs.save(new ArenaRun(report, data.synthetic(), body));
            return report;
        } catch (DataIntegrityViolationException e) {
            return runs.findByRunKey(key).map(r -> read(r.getReportJson())).orElseThrow(() -> e);
        }
    }

    private ArenaReport read(String value) {
        try {
            return json.readValue(value, ArenaReport.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored arena run cannot be read", e);
        }
    }
}
