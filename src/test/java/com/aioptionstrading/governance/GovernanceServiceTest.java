package com.aioptionstrading.governance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aioptionstrading.audit.EvidenceKind;
import com.aioptionstrading.audit.EvidenceService;
import com.aioptionstrading.config.TradingEnvironmentGuard;
import com.aioptionstrading.decision.DecisionType;
import java.util.List;
import org.junit.jupiter.api.Test;

class GovernanceServiceTest {

    private final EvidenceService evidence = mock(EvidenceService.class);
    private final TradingEnvironmentGuard environment = mock(TradingEnvironmentGuard.class);

    private static GovernanceRequest request(DecisionType action) {
        return new GovernanceRequest(7L, "decision-1", action, "SPY", "APPROVED", "risk-v1", "Open a put spread");
    }

    private GovernanceService service(GovernanceGateway gateway, boolean required, boolean live) {
        when(environment.liveTradingEnabled()).thenReturn(live);
        return new GovernanceService(gateway, new GovernanceProperties(required, StubGovernanceGateway.Mode.UNAVAILABLE),
                environment, evidence);
    }

    private static GovernanceGateway answering(GovernanceVerdict.Status status) {
        return new GovernanceGateway() {
            @Override
            public String name() {
                return "fake";
            }

            @Override
            public GovernanceVerdict review(GovernanceRequest request) {
                return new GovernanceVerdict(status, "fake", "ref-1", List.of("said " + status));
            }
        };
    }

    @Test
    void stubSaysPlainlyThatNoGovernanceIsConnected() {
        GovernanceVerdict v = new StubGovernanceGateway(StubGovernanceGateway.Mode.UNAVAILABLE)
                .review(request(DecisionType.ENTER));
        assertThat(v.status()).isEqualTo(GovernanceVerdict.Status.UNAVAILABLE);
        assertThat(v.reasons().get(0)).contains("Capstead");
    }

    @Test
    void failsClosedWhenRequiredAndUnavailable() {
        GovernanceService.Outcome o = service(new StubGovernanceGateway(StubGovernanceGateway.Mode.UNAVAILABLE), true,
                false).review(request(DecisionType.ENTER), "test");
        assertThat(o.allowed()).isFalse();
        assertThat(o.required()).isTrue();
    }

    @Test
    void failsClosedWhenTheGatewayThrows() {
        GovernanceGateway broken = new GovernanceGateway() {
            @Override
            public String name() {
                return "broken";
            }

            @Override
            public GovernanceVerdict review(GovernanceRequest request) {
                throw new IllegalStateException("timeout");
            }
        };
        GovernanceService.Outcome o = service(broken, true, false).review(request(DecisionType.ENTER), "test");
        assertThat(o.allowed()).isFalse();
        assertThat(o.verdict().status()).isEqualTo(GovernanceVerdict.Status.UNAVAILABLE);
    }

    @Test
    void liveTradingAlwaysRequiresGovernanceAndIgnoresStubApprovals() {
        GovernanceService s = service(new StubGovernanceGateway(StubGovernanceGateway.Mode.APPROVE_ALL), false, true);
        GovernanceService.Outcome o = s.review(request(DecisionType.ENTER), "test");
        assertThat(o.required()).isTrue();
        assertThat(o.allowed()).isFalse();
    }

    @Test
    void paperWithoutGovernanceRequiredProceedsAndSaysWhy() {
        GovernanceService.Outcome o = service(new StubGovernanceGateway(StubGovernanceGateway.Mode.UNAVAILABLE), false,
                false).review(request(DecisionType.ENTER), "test");
        assertThat(o.allowed()).isTrue();
        assertThat(o.reasons()).anyMatch(r -> r.contains("not required"));
    }

    @Test
    void anExplicitRejectionAlwaysBlocksNewRisk() {
        assertThat(service(answering(GovernanceVerdict.Status.REJECTED), false, false)
                .review(request(DecisionType.ENTER), "test").allowed()).isFalse();
    }

    @Test
    void aRealApprovalAllowsNewRiskWhenRequired() {
        assertThat(service(answering(GovernanceVerdict.Status.APPROVED), true, true)
                .review(request(DecisionType.ENTER), "test").allowed()).isTrue();
    }

    @Test
    void exitsAndReductionsAreNeverBlocked() {
        GovernanceService s = service(answering(GovernanceVerdict.Status.REJECTED), true, true);
        assertThat(s.review(request(DecisionType.EXIT), "test").allowed()).isTrue();
        assertThat(s.review(request(DecisionType.REDUCE), "test").allowed()).isTrue();
    }

    @Test
    void everyReviewIsRecordedAsEvidence() {
        service(answering(GovernanceVerdict.Status.APPROVED), true, false).review(request(DecisionType.ENTER), "alice");
        verify(evidence).record(eq(EvidenceKind.GOVERNANCE_DECISION), eq(7L), eq("decision"), eq("decision-1"), any(),
                eq("alice"));
    }
}
