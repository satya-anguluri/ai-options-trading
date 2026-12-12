# Adaptive Exit Engine (INT-009)

The exit engine looks at one open position at a time and proposes what to do with it: hold, sell
part, close, roll or transform. It is deterministic: the same position, evidence and stored state
always give the same decision, with the reasons and the policy version that produced it.

Code: `com.aioptionstrading.exit`.

| Piece | What it does |
| --- | --- |
| `AdaptiveExitEngine` | Applies the rules below to one position |
| `ExitPolicy` | Every threshold, with `ExitPolicy.defaults()` as version `exit-v1` |
| `ManagedPosition` | The position: units, what was paid, what closing now would bring, worst-case loss and profit, expiration, short legs, holdings |
| `ExitContext` | Evidence: thesis, trend, adverse news, how fresh they are, a working exit, recorded backtest or paper evidence, a roll or transformation to consider, account risk and kill switch |
| `ExitState` | Best gain seen so far and units held at the start, kept between evaluations |
| `ExitDecisionService` | Records proposed exits and stored state, and blocks a second exit while one is open |
| `ExitReplay`, `FixedTargetExit` | Replays a price path through the engine and through a fixed dollar target, for comparison |

## Measuring gains

Money is per strategy unit with the contract multiplier applied. A position's gain is what closing
it now would bring at executable prices (bids for long legs, asks for short legs, after closing
costs) minus what was paid to open it. Gains and losses are measured against the risk base: the
worst-case loss when it is bounded, otherwise the debit paid. A position opened for a credit must
have a bounded worst-case loss.

## Rules, in order

1. **Nothing twice, nothing stale.** If an exit for the position is already proposed or working, or
   the quotes are older than `maxQuoteAge` (2 minutes), the answer is `DEFER` and nothing is decided.
2. **Thesis invalidated:** close everything (`THESIS_EXIT`).
3. **Loss stop:** a loss of `stopLoss` (50%) of the risk base closes the position (`LOSS_EXIT`).
   While the thesis is weakened the stop tightens to `weakenedStopLoss` (30%).
4. **Expiration and assignment:** at or within `minDaysToExpiry` (5 days), or when a short leg is in
   the money with less than `assignmentExtrinsic` ($0.10 a share) of time value, or with less time
   value than a dividend due before expiration, the position is rolled if a roll is offered and
   approved (see below), and closed otherwise (`EXPIRY_EXIT`, `ASSIGNMENT_EXIT`).
5. **Trailing protection:** once the best gain reaches `trailingActivation` (30% of risk), giving
   back more than `trailingGiveback` (35%) of it closes the position (`TRAILING_EXIT`). The
   allowance tightens to `tightGiveback` (15%) when the trend is not with the trade, the thesis is
   not valid or there is adverse news.
6. **Profit target:** a position whose profit is bounded closes at `profitTarget` (50% of its
   maximum profit), unless the trade can run. It can run only while a trailing stop is already
   active to protect the gain, the thesis is valid, the trend
   is with it, there is no adverse news, the evidence is fresh, it is outside the expiration window,
   and any recorded evidence from at least `minEdgeSample` (30) trades does not show that holding on
   has no edge. Then it is held under trailing protection until `fullCapture` (80%), where it
   always closes (`PROFIT_EXIT`).
7. **Partial sale:** on fresh evidence, a position of two or more units sells `partialFraction` (half, rounded down,
   keeping at least one) once its gain reaches `partialAt` (50% of risk). It is offered once: after
   a partial sale fills the position has fewer units than at the start and it is not offered again.
   If the sale is canceled, it is offered again.
8. **Transformation:** on fresh evidence, a transformation offered while the trend or thesis no
   longer fully supports the trade is taken when it is safe and approved.
9. Otherwise **hold**, with the trailing stop if one is active.

When thesis, trend or news evidence is missing or older than `maxEvidenceAge` (30 minutes), it is
treated as unknown: only the mechanical rules (loss, expiration, assignment, trailing and the
profit target) can act. There is no partial sale or transformation, and the position is not
allowed to run past its target.

The best gain behind trailing protection is taken only from fresh quotes: a position seen for the
first time starts at zero, and a deferred evaluation changes nothing.

## Rolls and transformations

The caller offers a `RollCandidate`: everything to be held in the underlying afterwards, the cash
available, price limits for the buys, and a Capital Guardian proposal for the whole new position
(action `ROLL`). The engine accepts it only if:

- every option held now and afterwards is in the position's underlying, and the proposal is for
  that underlying and for as many strategy units as the target holds (the largest whole number
  dividing every option leg's quantity), so the Guardian judges the position that will be held;
- `TransformationValidator` finds an order of steps that never leaves a short leg uncovered, and
- the Capital Guardian approves the new position in full on the current risk state and kill switch.

Otherwise the reason is recorded and the engine falls back: near expiration or assignment it
closes the position, and for a transformation it holds. While trading is halted the guardian
refuses rolls, so the position is closed instead.

## Pending orders and restarts

`ExitDecisionService` keeps:

- each proposed exit (`exit_decisions`), with its action, units, gain, trailing stop, reasons,
  policy version and status: `PROPOSED`, `SUBMITTED`, `FILLED`, `CANCELED` or `REJECTED`. Statuses
  only move forward;
- for a roll or transformation, the checked candidate, step plan and Guardian verdict as JSON
  (`replacement`), so after a restart the replacement can be rebuilt and checked again before it
  is sent;
- the engine's state per position (`exit_position_states`), so trailing protection carries on from
  the best gain already seen after a restart. A save keeps the higher of the stored and the new
  best gain, so an evaluation that read an older state and records late never lowers it.

Recording a decision and moving a record's status both take the account lock first, so a fill and
a cancel that arrive together are applied one after the other.

A position has at most one open exit (proposed or submitted). This is enforced in the database by a
unique column that is cleared when the exit closes, so two job runs after a restart cannot both
record one. A job should:

1. read `state(...)` and `openExit(...)` for the position;
2. evaluate, passing whether an exit is open as `workingExitOrder`;
3. `record(...)` the decision, and send an order only for a newly recorded exit;
4. move the record with `submitted`, `filled`, `canceled` or `rejected` as the order goes.

Exits are approved by the Capital Guardian without size limits because they take risk off. Order
submission (INT-012) still goes through `RiskCheckService` with the decision's type (`EXIT`,
`REDUCE` or `ROLL`).

## Comparing with a fixed target

`ExitReplay` runs the same recorded path of close values through the engine and through
`FixedTargetExit` (sell everything at a fixed dollar gain or loss), assuming each sale fills at that
step's value and closing whatever is left at the end. `ExitReplayTest` shows a trending winner
earning $680 against $240 for a $50 target, and a reversal kept at +$50 by the trailing stop
instead of riding down to the stop loss. These are illustrations of the rules, not evidence of an
edge: historical validation belongs to INT-007.

## Not covered yet

- Producing the evidence: thesis status, trend and news come from market intelligence (INT-005),
  and recorded edges from historical validation (INT-007).
- Finding roll and transformation candidates: the caller supplies them, for example from the
  strategy evaluator (INT-006).
- Capital recovery policies on top of partial sales (INT-010) and the job that runs the engine on
  open positions and sends orders (INT-012).
