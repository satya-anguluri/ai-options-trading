package com.aioptionstrading.entry;

import static com.aioptionstrading.entry.EntryFixtures.ENGINE;
import static com.aioptionstrading.entry.EntryFixtures.NOW;
import static com.aioptionstrading.entry.EntryFixtures.evidence;
import static com.aioptionstrading.entry.EntryFixtures.flat;
import static com.aioptionstrading.entry.EntryFixtures.plan;
import static com.aioptionstrading.entry.EntryFixtures.quote;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.NotFoundException;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskVerdict;
import java.util.Currency;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class EntryDecisionServiceTest {

    @Autowired
    EntryDecisionService entries;

    @Autowired
    AccountService accounts;

    private long newAccount() {
        return accounts.open("Entry test", AccountOwnerType.INDIVIDUAL, null, Currency.getInstance("USD")).getId();
    }

    @Test
    void storesThePlanOnceAndReadsItBackUnchanged() {
        long account = newAccount();
        entries.createPlan(account, plan());

        assertThat(entries.plan(account, "pos-xyz")).isEqualTo(plan());
        assertThatThrownBy(() -> entries.createPlan(account, plan())).hasMessageContaining("plans are fixed");
    }

    @Test
    void recordsEachDecisionWithItsInputsAndVersions() {
        long account = newAccount();
        entries.createPlan(account, plan());
        EntryEvidence e = evidence(NOW);
        EntryQuote q = quote("200", NOW);
        EntryDecision d = ENGINE.initial(plan(), e, q, flat(NOW), KillSwitchState.ACTIVE);

        EntryDecisionRecord r = entries.record(account, d, e, q, null, flat(NOW), KillSwitchState.ACTIVE);

        assertThat(r.getAction()).isEqualTo(EntryAction.ENTER);
        assertThat(r.getUnits()).isEqualTo(4);
        assertThat(r.getRiskStatus()).isEqualTo(RiskVerdict.Status.APPROVED);
        assertThat(r.getStrategyVersion()).isEqualTo("bull-call-spread@1");
        assertThat(r.getPolicyVersion()).isEqualTo("entry-v1");
        assertThat(r.getInputsJson()).contains("\"thesis\":\"VALID\"").contains("\"unitPrice\":200")
                .contains("\"underlyingPrice\":102").contains("\"risk\":{").contains("\"equity\":100000")
                .contains("\"killSwitch\":\"ACTIVE\"").contains("\"verdict\":{")
                .contains("\"status\":\"APPROVED\"");
        assertThat(entries.history(account, "pos-xyz")).hasSize(1);
    }

    @Test
    void aDecisionNeedsItsPlanInTheSameAccount() {
        long account = newAccount();
        long other = newAccount();
        entries.createPlan(account, plan());
        EntryDecision d = ENGINE.initial(plan(), evidence(NOW), quote("200", NOW), flat(NOW), KillSwitchState.ACTIVE);

        assertThatThrownBy(() -> entries.record(other, d, evidence(NOW), quote("200", NOW), null, flat(NOW),
                KillSwitchState.ACTIVE))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> entries.plan(other, "pos-xyz")).isInstanceOf(NotFoundException.class);
    }
}
