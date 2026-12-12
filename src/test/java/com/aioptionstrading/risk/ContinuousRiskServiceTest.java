package com.aioptionstrading.risk;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.Currency;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ContinuousRiskServiceTest {

    @Autowired AccountService accounts;
    @Autowired KillSwitchService killSwitch;
    @Autowired ContinuousRiskService monitor;
    @Autowired Clock clock;

    RiskState state(String equity, String peak) {
        BigDecimal e = new BigDecimal(equity);
        return new RiskState(clock.instant(), e, new BigDecimal(peak), BigDecimal.ZERO, e, BigDecimal.ZERO,
                BigDecimal.ZERO, e, List.of(), true);
    }

    long account() {
        return accounts.open("Monitor", AccountOwnerType.INDIVIDUAL, null, Currency.getInstance("USD")).getId();
    }

    @Test
    void aHardBreachHaltsOnceAndNeverResumes() {
        long id = account();

        ContinuousRiskService.Result first = monitor.monitor(id, state("80000", "100000"), MarginUsage.none(),
                RiskPolicy.defaults(), FinancingPolicy.defaults());
        assertThat(first.halted()).isTrue();
        assertThat(killSwitch.current(id)).isEqualTo(KillSwitchState.HALTED);
        KillSwitchEvent event = killSwitch.history(id).get(0);
        assertThat(event.getReason()).isEqualTo("Automatic halt: Drawdown from peak is 20.0%");
        assertThat(event.getChangedBy()).isEqualTo(ContinuousRiskService.ACTOR);

        ContinuousRiskService.Result again = monitor.monitor(id, state("80000", "100000"), MarginUsage.none(),
                RiskPolicy.defaults(), FinancingPolicy.defaults());
        assertThat(again.halted()).isFalse();
        assertThat(killSwitch.history(id)).hasSize(1);

        ContinuousRiskService.Result healthy = monitor.monitor(id, state("100000", "100000"), MarginUsage.none(),
                RiskPolicy.defaults(), FinancingPolicy.defaults());
        assertThat(healthy.assessment().withinLimits()).isTrue();
        assertThat(killSwitch.current(id)).isEqualTo(KillSwitchState.HALTED);
    }

    @Test
    void softBreachesAreReportedWithoutHalting() {
        long id = account();
        Exposure heavy = new Exposure("XYZ", "Tech", "megacap", new BigDecimal("8000"), BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO);
        RiskState s = new RiskState(clock.instant(), new BigDecimal("100000"), new BigDecimal("100000"), BigDecimal.ZERO,
                new BigDecimal("100000"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100000"), List.of(heavy), true);

        ContinuousRiskService.Result r = monitor.monitor(id, s, null, RiskPolicy.defaults(), FinancingPolicy.defaults());

        assertThat(r.halted()).isFalse();
        assertThat(r.assessment().soft()).isNotEmpty();
        assertThat(killSwitch.current(id)).isEqualTo(KillSwitchState.ACTIVE);
    }

    @Test
    void aBreachDuringRecoveryHaltsAgain() {
        long id = account();
        killSwitch.halt(id, "manual", "test");
        killSwitch.beginRecovery(id, "back", "test");

        ContinuousRiskService.Result r = monitor.monitor(id, state("80000", "100000"), MarginUsage.none(),
                RiskPolicy.defaults(), FinancingPolicy.defaults());

        assertThat(r.halted()).isTrue();
        assertThat(killSwitch.current(id)).isEqualTo(KillSwitchState.HALTED);
    }
}
