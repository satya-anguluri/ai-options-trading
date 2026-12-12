package com.aioptionstrading.arena;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    @Transactional
    public ArenaReport run(HistoricalDataset data, ArenaConfig config) {
        String key = StrategyArena.runKey(data, config);
        return runs.findByRunKey(key).map(r -> read(r.getReportJson())).orElseGet(() -> {
            ArenaReport report = arena.run(data, config, clock.instant());
            try {
                runs.save(new ArenaRun(report, data.synthetic(), json.writeValueAsString(report)));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Could not store arena run", e);
            }
            return report;
        });
    }

    private ArenaReport read(String value) {
        try {
            return json.readValue(value, ArenaReport.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored arena run cannot be read", e);
        }
    }
}
