# Capital recovery and withdrawals

Package `com.aioptionstrading.recovery`. Everything here proposes; nothing places an order or
moves money.

## Getting a position's outlay back

`RecoveringPosition` holds a position bought for a debit: units, total outlay with costs, the
worst-case loss of one unit still held, what closing one unit brings now after costs, and every
partial `Sale` since. Its `status()` gives realized proceeds net of costs, how much of the outlay
they cover, the remaining basis, the units left, and their max loss and value.

A sale counts whole strategy units only. For a spread each `LegFill` has its ratio, and a sale's
units are the fewest any leg filled by its ratio. If a leg filled more than that, the sale is
unbalanced: the position is flagged and recovery is not claimed until the legs are evened up.

`RecoveryPlanner` with `RecoveryPolicy` (default `recovery-v1`: keep at least 1 unit, sell nothing
unless recovery is reachable, 90-day target) proposes the fewest whole units to sell:

| Outcome | When |
| --- | --- |
| `ALREADY_RECOVERED` | net proceeds already cover the outlay |
| `SELL_TO_RECOVER` | selling `unitsToSell` covers what is still out and keeps the rest |
| `PARTIAL_PROGRESS` | the policy allows it and even the most sellable units fall short |
| `NOT_FEASIBLE` | a single unit, nothing sellable after the minimum kept, a close value of zero or less, or proceeds too small |
| `UNBALANCED` | a sale's legs filled out of proportion |

The planner only sells. The 90-day target is reported as `MET`, `ON_TRACK` or `BEHIND` and never
changes the proposal: a position behind target is not sold faster or added to.

## Withdrawals

Account level, separate from any one position. `CashPosition` takes settled cash, collateral,
pending orders, a deliberate reserve, known obligations, contributed capital and equity. Free cash
is settled cash minus every claim. Profit is equity over principal still in the account. Withdrawals
count against gains first, so a profit payout does not shrink principal and is never counted as
profit twice; only withdrawals beyond every gain made count as return of capital.

`WithdrawalPlanner` with `WithdrawalPolicy` (default `withdrawal-v1`: 50% of free cash, profit
only, $100 minimum) splits free cash into a proposed withdrawal and what stays to reinvest, and
tells profit apart from return of capital.

`WithdrawalService.propose` reads settled cash and contributions (deposits minus withdrawals) from
the cash ledger and takes the other claims from the caller. It only reads; a withdrawal enters the
ledger once a person has made it at the brokerage.

## Pooled capital

`UnitLedger` is the extension point for several contributors sharing one account: contributions buy
units at the current value per unit (10 before the first), redemptions pay at it, so each
contributor shares gains from when they joined. It is pure math and not wired to the ledger yet.
