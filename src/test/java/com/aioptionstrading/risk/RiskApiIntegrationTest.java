package com.aioptionstrading.risk;

import com.aioptionstrading.TestAuth;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aioptionstrading.account.Account;
import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.NotFoundException;
import com.aioptionstrading.decision.Decision;
import com.aioptionstrading.decision.DecisionRepository;
import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.decision.EvidenceType;
import java.time.Instant;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RiskApiIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    AccountService accounts;

    @Autowired
    KillSwitchService killSwitch;

    @Autowired
    RiskCheckService riskChecks;

    @Autowired
    DecisionRepository decisions;

    private long newAccount() {
        Account a = accounts.open("Risk test", AccountOwnerType.INDIVIDUAL, null, Currency.getInstance("USD"));
        return a.getId();
    }

    @Test
    void haltThroughApiThenRecoverOnlyStepByStep() throws Exception {
        long id = newAccount();
        String base = "/api/v1/accounts/" + id + "/risk/kill-switch";
        mvc.perform(get(base).with(TestAuth.admin())).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("ACTIVE"));
        mvc.perform(post(base + "/halt").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Broker outage\",\"requestedBy\":\"satya\"}").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("HALTED"))
                .andExpect(jsonPath("$.history[0].reason").value("Broker outage"));
        mvc.perform(post(base + "/halt").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"\"}").with(TestAuth.admin()))
                .andExpect(status().isBadRequest());

        assertThatThrownBy(() -> killSwitch.resume(id, "skip recovery", "test"))
                .isInstanceOf(IllegalKillSwitchTransitionException.class);
        killSwitch.beginRecovery(id, "Broker back", "test");
        assertThat(killSwitch.current(id)).isEqualTo(KillSwitchState.RECOVERY);
        killSwitch.resume(id, "Stable for a day", "test");
        assertThat(killSwitch.current(id)).isEqualTo(KillSwitchState.ACTIVE);
        assertThat(killSwitch.history(id)).hasSize(3);
    }

    @Test
    void everyCheckIsRecordedWithReasonsAndPolicyVersion() throws Exception {
        long id = newAccount();
        killSwitch.halt(id, "Manual stop", "test");
        RiskVerdict blocked = riskChecks.check(id, null, CapitalGuardianTest.spread(DecisionType.ENTER, 2),
                CapitalGuardianTest.flat());
        assertThat(blocked.approved()).isFalse();
        RiskVerdict unknown = riskChecks.check(id, null, CapitalGuardianTest.spread(DecisionType.EXIT, 1), null);
        assertThat(unknown.reasons()).contains("Risk state is unknown");

        mvc.perform(get("/api/v1/accounts/" + id + "/risk/checks").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].policyVersion").value(RiskPolicy.DEFAULT_VERSION))
                .andExpect(jsonPath("$[1].killSwitch").value("HALTED"))
                .andExpect(jsonPath("$[1].status").value("REJECTED"));
    }

    @Test
    void checkCannotBeLinkedToAnotherAccountsDecision() {
        long mine = newAccount();
        long theirs = newAccount();
        Instant now = Instant.now();
        Decision decision = decisions.save(new Decision(theirs, DecisionType.ENTER, "Their decision", "policy-1",
                EvidenceType.PAPER, now, now));
        assertThatThrownBy(() -> riskChecks.check(mine, decision.getId(),
                CapitalGuardianTest.spread(DecisionType.ENTER, 1), CapitalGuardianTest.flat()))
                .isInstanceOf(NotFoundException.class);
        assertThat(riskChecks.check(theirs, decision.getId(), CapitalGuardianTest.spread(DecisionType.ENTER, 1),
                CapitalGuardianTest.flat()).approved()).isFalse(); // stale fixture time, but recorded
    }

    @Test
    void unknownAccountIsNotFound() throws Exception {
        mvc.perform(get("/api/v1/accounts/999999/risk/kill-switch").with(TestAuth.admin())).andExpect(status().isNotFound());
    }
}
