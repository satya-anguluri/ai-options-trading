package com.aioptionstrading.entry;

import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.NotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.aioptionstrading.risk.KillSwitchState;
import com.aioptionstrading.risk.RiskState;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores each position's entry plan once, before its first entry, and every entry decision with
 * the rationale, the inputs it was made from and the strategy and policy versions, so a decision
 * can be replayed and explained later.
 */
@Service
public class EntryDecisionService {

    private final EntryPlanRepository plans;
    private final EntryDecisionRepository decisions;
    private final AccountService accounts;
    private final ObjectMapper json;

    public EntryDecisionService(EntryPlanRepository plans, EntryDecisionRepository decisions,
            AccountService accounts, ObjectMapper json) {
        this.plans = plans;
        this.decisions = decisions;
        this.accounts = accounts;
        this.json = json;
    }

    /** Stores a new plan. A plan cannot be replaced once stored. */
    @Transactional
    public EntryPlanRecord createPlan(long accountId, EntryPlan plan) {
        accounts.lock(accountId);
        if (plans.findByAccountIdAndPositionKey(accountId, plan.positionId()).isPresent()) {
            throw new IllegalStateException("Position " + plan.positionId() + " already has a plan; plans are fixed");
        }
        return plans.save(new EntryPlanRecord(accountId, plan, write(plan)));
    }

    @Transactional(readOnly = true)
    public EntryPlan plan(long accountId, String positionKey) {
        return read(planRecord(accountId, positionKey).getPlanJson(), EntryPlan.class);
    }

    /**
     * Records a decision with every input it was made from: evidence, quote, position state, the
     * account's risk state and kill-switch mode, and the Capital Guardian's full verdict. The plan
     * must exist and the decision must be for its position.
     */
    @Transactional
    public EntryDecisionRecord record(long accountId, EntryDecision decision, EntryEvidence evidence,
            EntryQuote quote, EntryState state, RiskState risk, KillSwitchState killSwitch) {
        EntryPlanRecord plan = planRecord(accountId, decision.positionId());
        if (!plan.getStrategyVersion().equals(decision.strategyVersion())) {
            throw new IllegalArgumentException("Decision is for strategy " + decision.strategyVersion()
                    + " but the plan is for " + plan.getStrategyVersion());
        }
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("evidence", evidence);
        inputs.put("quote", quote);
        inputs.put("state", state);
        inputs.put("risk", risk);
        inputs.put("killSwitch", killSwitch);
        inputs.put("verdict", decision.verdict());
        return decisions.save(new EntryDecisionRecord(accountId, plan.getId(), decision, write(inputs)));
    }

    @Transactional(readOnly = true)
    public List<EntryDecisionRecord> history(long accountId, String positionKey) {
        return decisions.findByAccountIdAndPlanIdOrderByIdAsc(accountId, planRecord(accountId, positionKey).getId());
    }

    private EntryPlanRecord planRecord(long accountId, String positionKey) {
        accounts.require(accountId);
        return plans.findByAccountIdAndPositionKey(accountId, positionKey)
                .orElseThrow(() -> new NotFoundException("No entry plan for " + positionKey + " in account " + accountId));
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot record entry inputs", e);
        }
    }

    private <T> T read(String text, Class<T> type) {
        try {
            return json.readValue(text, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored entry plan cannot be read", e);
        }
    }
}
