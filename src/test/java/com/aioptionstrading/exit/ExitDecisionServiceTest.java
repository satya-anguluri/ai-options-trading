package com.aioptionstrading.exit;

import static com.aioptionstrading.exit.ExitFixtures.ENGINE;
import static com.aioptionstrading.exit.ExitFixtures.spread;
import static com.aioptionstrading.exit.ExitFixtures.supportive;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.NotFoundException;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ExitDecisionServiceTest {

    @Autowired
    ExitDecisionService exits;

    @Autowired
    AccountService accounts;

    private long newAccount() {
        return accounts.open("Exit test", AccountOwnerType.INDIVIDUAL, null, Currency.getInstance("USD")).getId();
    }

    /** One evaluation as a running job would do it: read what is stored, decide, record. */
    private Optional<ExitDecisionRecord> run(long account, ManagedPosition position) {
        ExitContext context = supportive()
                .workingExitOrder(exits.openExit(account, position.positionId()).isPresent()).build();
        ExitDecision decision = ENGINE.evaluate(position, context,
                exits.state(account, position.positionId()).orElse(null));
        return exits.record(account, decision);
    }

    @Test
    void recordsAnExitWithItsReasonsAndPolicyVersion() {
        long account = newAccount();

        ExitDecisionRecord r = run(account, spread(4, "-100")).orElseThrow();

        assertThat(r.getAction()).isEqualTo(ExitAction.LOSS_EXIT);
        assertThat(r.getUnits()).isEqualTo(4);
        assertThat(r.getStatus()).isEqualTo(ExitDecisionRecord.Status.PROPOSED);
        assertThat(r.getPolicyVersion()).isEqualTo("exit-v1");
        assertThat(r.getReasons()).anyMatch(reason -> reason.contains("50% stop"));
    }

    @Test
    void aRestartDoesNotProposeTheSameExitTwice() {
        long account = newAccount();
        ExitDecisionRecord first = run(account, spread(4, "-100")).orElseThrow();

        // After a restart the job runs again on a worse quote: the open exit is found and kept.
        assertThat(run(account, spread(4, "-120"))).isEmpty();
        // A decision recorded directly is still not added while the first is open.
        ExitDecision again = ENGINE.evaluate(spread(4, "-130"), supportive().build(), null);
        assertThat(exits.record(account, again)).get().extracting(ExitDecisionRecord::getId).isEqualTo(first.getId());
        assertThat(exits.history(account, "pos-1")).hasSize(1);
    }

    @Test
    void anotherExitCanBeProposedOnceTheFirstIsCanceled() {
        long account = newAccount();
        ExitDecisionRecord first = run(account, spread(4, "-100")).orElseThrow();
        exits.submitted(account, first.getId(), "aiot-paper-exit-1");
        exits.canceled(account, first.getId(), "Not filled before the close");

        ExitDecisionRecord second = run(account, spread(4, "-110")).orElseThrow();

        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(exits.history(account, "pos-1")).extracting(ExitDecisionRecord::getStatus)
                .containsExactly(ExitDecisionRecord.Status.CANCELED, ExitDecisionRecord.Status.PROPOSED);
    }

    @Test
    void trailingProtectionSurvivesARestart() {
        long account = newAccount();
        assertThat(run(account, spread(1, "200"))).isEmpty(); // runs past the target, best gain $200 stored

        ExitDecisionRecord r = run(account, spread(1, "125")).orElseThrow();

        assertThat(exits.state(account, "pos-1")).hasValue(new ExitState(new BigDecimal("200.0000"), 1));
        assertThat(r.getAction()).isEqualTo(ExitAction.TRAILING_EXIT);
        assertThat(r.getTrailingStopGain()).isEqualByComparingTo("130");
    }

    @Test
    void anEvaluationThatRecordsLateNeverLowersTheBestGain() {
        long account = newAccount();
        // Two runs read the same empty state; the one that saw +$200 records first.
        ExitDecision high = ENGINE.evaluate(spread(1, "200"), supportive().build(), null);
        ExitDecision low = ENGINE.evaluate(spread(1, "100"), supportive().build(), null);

        exits.record(account, high);
        exits.record(account, low);

        assertThat(exits.state(account, "pos-1")).hasValue(new ExitState(new BigDecimal("200.0000"), 1));
    }

    @Test
    void aRollIsRecordedWithTheReplacementItChecked() {
        long account = newAccount();
        ExitDecision roll = ENGINE.evaluate(
                spread(4, "20", java.time.LocalDate.parse("2027-01-08"), java.util.List.of(), ExitFixtures.NOW),
                supportive().candidate(ExitFixtures.rollToMarch(4)).riskState(ExitFixtures.flat()).build(), null);

        ExitDecisionRecord r = exits.record(account, roll).orElseThrow();

        assertThat(r.getAction()).isEqualTo(ExitAction.ROLL);
        assertThat(r.getReplacementJson()).contains("\"description\":\"the March 100/105 call spread\"")
                .contains("\"target\":[").contains("\"buyPriceLimits\":[{").contains("\"proposal\":{")
                .contains("\"plan\":{\"steps\":[").contains("\"verdict\":{\"status\":\"APPROVED\"");
        // Read back as after a restart.
        assertThat(exits.openExit(account, "pos-1")).get().extracting(ExitDecisionRecord::getReplacementJson)
                .isEqualTo(r.getReplacementJson());
    }

    @Test
    void anExitMovesOnlyForwardAndOnlyInItsOwnAccount() {
        long account = newAccount();
        long other = newAccount();
        ExitDecisionRecord r = run(account, spread(4, "-100")).orElseThrow();

        assertThatThrownBy(() -> exits.filled(account, r.getId())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> exits.submitted(other, r.getId(), "x")).isInstanceOf(NotFoundException.class);
        exits.submitted(account, r.getId(), "aiot-paper-exit-2");
        ExitDecisionRecord done = exits.filled(account, r.getId());

        assertThat(done.getStatus()).isEqualTo(ExitDecisionRecord.Status.FILLED);
        assertThat(done.getClientOrderId()).isEqualTo("aiot-paper-exit-2");
        assertThat(exits.openExit(account, "pos-1")).isEmpty();
        assertThatThrownBy(() -> exits.canceled(account, r.getId(), "late")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void positionsInDifferentAccountsDoNotBlockEachOther() {
        long a = newAccount();
        long b = newAccount();

        assertThat(run(a, spread(4, "-100"))).isPresent();
        assertThat(run(b, spread(4, "-100"))).isPresent();
    }

    @Test
    void aClosedPositionForgetsItsState() {
        long account = newAccount();
        run(account, spread(1, "200"));

        exits.closed(account, "pos-1");

        assertThat(exits.state(account, "pos-1")).isEmpty();
    }
}
