package com.aioptionstrading.paper;

import com.aioptionstrading.risk.RiskCheckService;
import com.aioptionstrading.risk.RiskState;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.risk.TradeProposal;
import java.util.Objects;

/**
 * Checks through {@link RiskCheckService}, which reads the account's kill switch and stores every
 * verdict. This is the gate to use when paper trading runs inside the application.
 */
public final class RecordedRiskGate implements RiskGate {

    private final RiskCheckService service;
    private final long accountId;

    public RecordedRiskGate(RiskCheckService service, long accountId) {
        this.service = Objects.requireNonNull(service, "service");
        this.accountId = accountId;
    }

    @Override
    public RiskVerdict check(TradeProposal proposal, RiskState state) {
        return service.check(accountId, null, proposal, state);
    }
}
