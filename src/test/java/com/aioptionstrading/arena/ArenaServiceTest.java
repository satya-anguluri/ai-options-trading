package com.aioptionstrading.arena;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ArenaServiceTest {

    @Autowired ArenaService arena;
    @Autowired ArenaRunRepository runs;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper json;

    @Test
    void storesARunAndReturnsTheSameRunForTheSameInputs() {
        HistoricalDataset data = SyntheticDataset.generate(11, List.of("AAA", "BBB"), LocalDate.of(2025, 1, 6), 90, 0);
        ArenaConfig config = new ArenaConfig(List.of(ArenaPortfolio.A_TECHNICAL, ArenaPortfolio.C_WHALES),
                List.of(new Simulator.Scenario(5_000, CapitalMode.FIXED)), Assumptions.defaults(), 40, 20, 1,
                PromotionCriteria.defaults());
        ArenaReport first = arena.run(data, config);
        ArenaReport again = arena.run(data, config);
        assertThat(again).isEqualTo(first);
        assertThat(runs.findByRunKey(first.runKey())).isPresent();
    }

    @Test
    void whenAnotherRequestStoresTheSameRunFirstItsRunIsReturned() throws Exception {
        HistoricalDataset data = SyntheticDataset.generate(12, List.of("AAA"), LocalDate.of(2025, 1, 6), 70, 0);
        ArenaConfig config = new ArenaConfig(List.of(ArenaPortfolio.A_TECHNICAL),
                List.of(new Simulator.Scenario(5_000, CapitalMode.FIXED)), Assumptions.defaults(), 40, 20, 1,
                PromotionCriteria.defaults());
        ArenaReport winner = new StrategyArena().run(data, config, java.time.Instant.parse("2020-01-01T00:00:00Z"));
        ArenaRun stored = new ArenaRun(winner, true, json.writeValueAsString(winner));
        ArenaRunRepository racing = org.mockito.Mockito.mock(ArenaRunRepository.class);
        org.mockito.Mockito.when(racing.findByRunKey(winner.runKey()))
                .thenReturn(java.util.Optional.empty(), java.util.Optional.of(stored));
        org.mockito.Mockito.when(racing.save(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("uq_arena_runs_key"));

        ArenaReport mine = new ArenaService(racing, json, java.time.Clock.systemUTC()).run(data, config);

        assertThat(mine).isEqualTo(winner);
    }
}
