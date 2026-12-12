package com.aioptionstrading.governance;

import com.aioptionstrading.audit.EvidenceKind;
import com.aioptionstrading.audit.EvidenceService;
import com.aioptionstrading.config.TradingEnvironmentGuard;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts a decision to governance and records the outcome as evidence. Fails closed: when governance
 * is required and the gateway is unavailable, errors or is a stub that approves everything, a
 * decision that adds risk is not allowed. Exits and reductions are always allowed, because blocking
 * them would trap risk. While live trading is enabled governance is always required and the stub's
 * approvals never count.
 */
public class GovernanceService {

    private static final Logger log = LoggerFactory.getLogger(GovernanceService.class);

    private final GovernanceGateway gateway;
    private final GovernanceProperties properties;
    private final TradingEnvironmentGuard environment;
    private final EvidenceService evidence;

    public GovernanceService(GovernanceGateway gateway, GovernanceProperties properties,
            TradingEnvironmentGuard environment, EvidenceService evidence) {
        this.gateway = gateway;
        this.properties = properties;
        this.environment = environment;
        this.evidence = evidence;
    }

    /** Whether the decision may proceed, with the verdict and why. */
    public record Outcome(boolean allowed, boolean required, GovernanceVerdict verdict, List<String> reasons) {
        public Outcome {
            reasons = List.copyOf(reasons);
        }
    }

    public boolean required() {
        return properties.required() || environment.liveTradingEnabled();
    }

    @Transactional
    public Outcome review(GovernanceRequest request, String requestedBy) {
        boolean required = required();
        GovernanceVerdict verdict;
        try {
            verdict = gateway.review(request);
        } catch (RuntimeException e) {
            log.warn("Governance gateway {} failed: {}", gateway.name(), e.getClass().getSimpleName());
            verdict = new GovernanceVerdict(GovernanceVerdict.Status.UNAVAILABLE, gateway.name(), null,
                    List.of("The governance gateway failed: " + e.getClass().getSimpleName()));
        }
        List<String> reasons = new ArrayList<>(verdict.reasons());
        boolean stubApproval = verdict.approved() && gateway instanceof StubGovernanceGateway;
        boolean allowed;
        if (request.reducesRisk()) {
            allowed = true;
            if (!verdict.approved()) {
                reasons.add("Allowed anyway: exits and reductions are never blocked by governance");
            }
        } else if (verdict.status() == GovernanceVerdict.Status.REJECTED) {
            allowed = false;
        } else if (!required) {
            allowed = true;
            if (!verdict.approved()) {
                reasons.add("Allowed: governance is not required in this environment");
            }
        } else if (stubApproval) {
            allowed = false;
            reasons.add("Rejected: governance is required and a stub approval does not count");
        } else {
            allowed = verdict.approved();
            if (!allowed) {
                reasons.add("Rejected: governance is required and did not approve");
            }
        }
        record Recorded(String gateway, String status, String reference, boolean required, boolean allowed,
                String action, String underlying, String riskStatus, String policyVersion, String summary,
                List<String> reasons) {
        }
        evidence.record(EvidenceKind.GOVERNANCE_DECISION, request.accountId(), "decision", request.subjectRef(),
                new Recorded(verdict.gateway(), verdict.status().name(), verdict.reference(), required, allowed,
                        request.action().name(), request.underlying(), request.riskStatus(), request.policyVersion(),
                        request.summary(), reasons),
                requestedBy);
        return new Outcome(allowed, required, verdict, reasons);
    }
}
