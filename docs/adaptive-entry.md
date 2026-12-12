# Adaptive Entry Engine (INT-008)

The entry engine decides a position's first entry and every addition to it. Everything that bounds
the position is fixed in a plan before the first contract is bought, and every decision is recorded
with its reasons, the inputs it was made from and the strategy and policy versions.

Code: `com.aioptionstrading.entry`.

| Piece | What it does |
| --- | --- |
| `EntryPlan` | Fixed before entry: position budget, reserved cash, initial units, planned additions, allowed kinds, minimum days to expiry, minimum time between entries, price steps, the averaging-down loss limit and invalidation conditions |
| `AdaptiveEntryEngine` | `initial(...)` for the first entry, `next(...)` for each step after it |
| `EntryEvidence` | Thesis and when it was last checked, trend, adverse news, volatility, earnings before expiry, underlying price |
| `EntryQuote` | Per-unit price, worst-case loss, cash, Greeks and stress loss from a fresh evaluation |
| `EntryState` | Units held, cost basis, worst-case loss, reserved cash used, additions made, last entry |
| `EntryDecisionService` | Stores each plan once and records every decision with its inputs as JSON |
| `EntryReplay` | Runs a path through the engine and through one entry of the same most units |

## The plan

- **Whole contracts only.** The initial entry and every addition are whole units.
- **No Martingale sizing.** Each planned addition is no larger than the one before it, nor than the
  initial entry. The plan is refused otherwise. At run time an addition is also never larger than
  the units already held.
- **Budget and reserved cash.** The position budget caps the worst-case loss of everything held,
  and the reserved cash caps what additions spend. Additions are cut to whole units that fit both.
- **Invalidation.** Every plan has at least one condition that ends the thesis: the underlying
  below or above a level, or a deadline without the expected move.
- **Fixed.** `EntryDecisionService.createPlan` stores a plan once per position and refuses another.

## First entry

`initial(...)` gives `ENTER` for the plan's initial units only when:

- quotes, evidence and the thesis check are fresh (2 minutes, 30 minutes and 4 hours by default);
- the thesis is valid, the trend is not against the trade, there is no adverse news, volatility is
  acceptable, liquidity passes and the strategy is eligible for execution;
- expiration is at least the plan's minimum days away and no invalidation is already met;
- the plan's most units, at today's worst-case loss per unit, fit the position budget;
- the Capital Guardian approves the whole initial size. If it would only allow fewer units, the
  answer is `NO_TRADE` and the plan must be made smaller, so the plan's proportions never silently
  change.

Otherwise the answer is `NO_TRADE`, with every reason.

## Additions

`next(...)` gives `ADD`, `HOLD` or `EXIT`:

1. Stale quotes give `HOLD`.
2. An invalidation condition met, or an invalidated thesis, gives `EXIT` for all units.
3. Stale evidence, all planned additions made, fewer days to expiry than the plan allows, earnings
   before expiry, or too little time since the last entry give `HOLD`.
4. The addition is classed against the last entry price: at least `stepUp` higher is **averaging
   up**, at least `stepDown` lower is **averaging down**, anything between is a **staged** addition.
   The plan must allow that kind.
5. Every kind needs a valid thesis, no adverse news, acceptable volatility and liquidity.
   - Averaging up needs the trend with the trade.
   - A staged addition needs a trend that is not against the trade.
   - Averaging down needs a trend that is not against the trade, a thesis re-checked **after** the
     last entry, and a loss within the plan's limit. A lower price alone never buys more.
6. The next planned size is cut to fit the position budget, reserved cash and units already held.
7. A fresh Capital Guardian check of that size (as an `ADD` naming the position) must approve it.
   It may cut it further. A rejection gives `HOLD` with the guardian's reasons.

Additions are for strategies bought for a debit, where a higher unit price means the trade is
working. The invalidation price is checked against the underlying price in the evidence.

## Recording

`EntryDecisionService.record(...)` stores, for every decision: action, kind, units, unit price,
reasons, the Capital Guardian's status and policy version, the strategy version and the engine
policy version, and the evidence, quote and state as JSON, so the decision can be explained and
replayed. Plans and decisions are tied to their account.

Migration: `V4__adaptive_entry.sql` (`entry_plans`, `entry_decisions`).

## Single versus adaptive entry

`EntryReplay` runs the same recorded path through the engine and through buying all the plan's
units at the first price. `EntryReplayTest` shows both sides:

- In a steady rise the single entry earns more ($720 against $515), because the adaptive entry buys
  later at higher prices and stops when its reserved cash runs out.
- When the thesis fails, the adaptive entry adds once on a re-checked thesis, adds nothing once the
  thesis weakens, and the invalidation closes it at a $485 loss. The single entry loses $990.

These illustrate the rules; whether adaptive entries help is for historical validation (INT-007).

## Not covered yet

- Producing the evidence (thesis, trend, news, volatility) is market intelligence (INT-005).
- Evaluating which strategy to plan, and the per-unit quote, comes from strategy evaluation
  (INT-006).
- The job that runs the engine and sends orders through `RiskCheckService` is paper trading
  (INT-012).
