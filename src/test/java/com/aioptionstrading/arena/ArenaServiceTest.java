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
}
