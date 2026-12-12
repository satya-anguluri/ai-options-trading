package com.aioptionstrading.paper;

import com.aioptionstrading.risk.RiskState;
import com.aioptionstrading.risk.RiskVerdict;
import com.aioptionstrading.risk.TradeProposal;

/** The Capital Guardian check every paper order passes through before it reaches the broker. */
@FunctionalInterface
public interface RiskGate {

    RiskVerdict check(TradeProposal proposal, RiskState state);
}
