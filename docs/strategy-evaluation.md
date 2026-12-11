# Strategy evaluation (INT-006)

Package `com.aioptionstrading.strategy.evaluation` turns an option chain into ranked, explained
strategy decisions. It is pure Java with no I/O, so it runs the same in backtests, paper trading
and tests. Market data providers (INT-002, INT-003) will supply `ChainSnapshot`s; the intelligence
layer (INT-005) will supply the `Outlook` and `MarketRegime`.

## Pipeline

1. **Registry** (`StrategyRegistry`): every `StrategyType` is supported for analysis. Execution is
   allowed only for defined-risk or fully covered strategies. Short straddles, short strangles,
   naked calls and call ratio spreads are analysis-only. Each registry has a version, recorded
   with every evaluation; `withExecutionDisabled` switches a strategy off under a new version.
2. **Candidates** (`CandidateGenerator`): one candidate per template, strikes chosen by delta. The
   primary expiry is the one in 30 to 120 days closest to 75 (the 60 to 120 day research horizon);
   calendars and diagonals buy an expiry at least 21 days later; LEAPS need 270 days or more
   and always expire after the short leg they cover. Covered calls, protective puts and collars
   hold as many shares as their contract delivers (usually 100); calls can only be sold against
   shares no other call covers. Cash-secured puts need the strike value in cash. All limits are in `GenerationPolicy`.
3. **Evaluation** (`StrategyEvaluator`), per strategy unit:
   - payoff at the first expiry: exact break-evens, maximum profit and loss when all legs expire
     together; modeled with Black-Scholes and flagged when some legs expire later;
   - capital or collateral (`null` when loss is unbounded);
   - position Greeks, from quotes or modeled and flagged;
   - liquidity (PASS, WARN or FAIL) from spread, open interest and volume;
   - modeled value: expected P&L, its standard deviation and probability of profit under a
     lognormal `Outlook`, less commissions, slippage and the interest the net debit would earn, so
     a fairly priced trade shows no edge;
   - a list of every assumption used.
4. **Ranking** (`StrategyRanker`): rejects anything not executable, unbounded, illiquid, too large
   for available cash, past the net delta limit, against the market direction, or without
   positive modeled edge, and records each reason. The rest are scored by edge per dollar of
   capital times regime fit, liquidity and historical evidence. An empty ranking means no trade.
5. **Transformations** (`TransformationValidator`): plans the change from current holdings to a
   target (buys, then closing sells, then opening sells) and checks after every step that no short
   option is uncovered and no stock is short. A safe plan still needs the target evaluated and
   ranked as a new decision.

## Example

`StrategyRankerTest.bullishViewRanksBullishDefinedRiskStrategies` runs the whole pipeline on a
synthetic chain: generate, evaluate, rank, and explain each rejection.
