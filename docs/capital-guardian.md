# Capital Guardian (INT-011)

Package `com.aioptionstrading.risk` is the pre-trade risk engine. Every entry, addition, exit and
transformation is a `TradeProposal`; `RiskCheckService.check` reads the account's kill switch, runs
`CapitalGuardian` and stores the verdict in `risk_checks` before returning it. Order submission
(INT-012) must go through it and send only the approved quantity.

## Checks, in order

1. **Known, fresh state.** An unknown, unreconciled or stale `RiskState` (older than 5 minutes by
   default) rejects everything, exits included.
2. **Exits and reductions** are approved, even while halted, because they only take risk off.
3. **Hard stops** for new risk: kill switch halted, strategy not executable in the registry,
   unbounded loss, failed liquidity, drawdown from peak at or past 15%, today's loss at or past
   3%, or 10 positions already open (entries only).
4. **Sizing.** The approved quantity is the most that fits every limit, all measured against
   current equity (which already includes realized gains and unrealized losses):
   - worst-case loss of the new position: 2% of equity;
   - combined worst-case loss per underlying 5%, per sector 15%, per correlated group 10%;
   - cash: settled cash less collateral and working orders, capped by options buying power, less a
     20% reserve. Options buying power is used as reported, never assumed to equal equity margin;
   - stress: total loss in each position's worst scenario at most 10% of equity;
   - net delta within 500 shares and net vega within $1,000 per point, unless the trade moves
     them toward zero;
   - during recovery from a halt, half the normal size.

Limits live in a versioned `RiskPolicy`; the version is stored with every verdict.

## Stress tests

`StressTester` revalues a position the next day under price gaps from -30% to +30% combined with
volatility shocks of -30%, 0 and +50%, and at the first expiration, and measures the cash needed
if short puts were assigned after a 30% fall.

## Allocation

`CapitalAllocator` takes ranked strategies (INT-006) best first and lets the guardian size each
one against the portfolio as it would stand after the earlier ones. What is not approved stays as
cash; with nothing approved the plan is no trade.

## Kill switch

`ACTIVE` → `HALTED` → `RECOVERY` → `ACTIVE`, each change with a reason and who made it, kept as
history in `kill_switch_events`. There is no automatic resume and no skipping recovery.

- `GET /api/v1/accounts/{id}/risk/kill-switch`: state and history
- `POST /api/v1/accounts/{id}/risk/kill-switch/halt` with `{"reason": "...", "requestedBy": "..."}`
- `GET /api/v1/accounts/{id}/risk/checks`: the 50 latest verdicts

Recovery and resume are service calls only until the API has authentication (INT-015).
