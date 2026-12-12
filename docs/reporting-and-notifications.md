# Reporting and notifications (INT-014, first part)

This part covers what the paper trading record can already support: the portfolio view, performance
reports, notifications and exports. Dashboard screens for market summaries, discovery, ranked
opportunities and Strategy Arena comparisons come once INT-005 and INT-007 are merged (see the end).

Every figure is labelled with where it came from (`EvidenceType`: BACKTEST, PAPER or LIVE), and every
total is worked out from the ledger, so a report cannot show a number the record does not support.

## Portfolio view (`reporting.PortfolioViews`)

Built from the broker's current state and the portfolio's ledger:

- positions with quantity, average cost, mark and unrealized profit or loss;
- pending orders;
- equity, cash and realized profit or loss (by average cost, commissions included);
- **recovered capital**: cash already returned from open positions by partial sales, up to their cost;
- **residual risk**: what open long options could still lose, their cost less what has been recovered
  (shorts add none; marks use each position's own multiplier, so shares and adjusted contracts are right);
- reinvestment or withdrawal **proposals**. They are suggestions only; nothing moves until the owner
  decides;
- an optional daily profit ambition, shown with today's progress as a **research objective**. It never
  makes the system trade and is not a promise of returns.

## Performance reports (`reporting.PerformanceReporter`)

Daily, weekly (Monday to Sunday) or monthly periods, each with opening and closing equity, the trading
result, commissions, operating costs, net result, every closed trade (wins and losses), and the
largest drawdown within the period. `reconciles` is true only when the periods add up exactly to the
ledger's own net result after costs.

## Notifications (`notify`)

`NotificationService.raise(portfolio, type, dedupKey, title, body)` keeps one notification per
`(portfolio, dedupKey)` (migration `V11__notifications.sql`), so the same event raised twice is one
notification. Each records its delivery status (PENDING, SENT, FAILED), attempts and last error;
`deliverPending()` retries up to `notifications.max-attempts` (default 5). It locks the pending rows
while it delivers, so two overlapping runs never send the same notification twice. A duplicate raise is
an insert that does nothing, so two callers raising the same new key at once both get the one row
without an error. A key longer than 120 characters is stored as its first 100 characters plus a hash,
the same way for storing and lookup.

`PaperNotifier` raises them from the paper record:

| Type | When |
| --- | --- |
| ENTRY, ADDITION | a buy opens or adds to a position (key: the fill) |
| PARTIAL_EXIT, EXIT | a sale or settlement reduces or closes it (key: the fill) |
| CAPITAL_RECOVERED | sales, after their commissions, have returned what an open position cost, buy commissions included |
| OUTAGE | the paper broker could not be reached (once a day) |
| RISK_BREACH | entries paused by reconciliation, the kill switch on, or a risk limit rejecting an order (once a day each) |
| THESIS_INVALIDATED | `thesisInvalidated(portfolio, candidateId, reason)`, called by the strategy |

The default channel writes to the application log and needs no credentials. A mail or chat channel is
one `NotificationChannel` bean; none is included, so nothing is sent anywhere outside the app.

Reads are always for one portfolio (`forPortfolio`), so one portfolio's notifications are never
listed with another's.

## Exports (`reporting.RecordExport`)

CSV of the full ledger, closed trades and period reports, each row labelled. Cells that a
spreadsheet would run as a formula are prefixed so they stay text.

## Still to do

- Dashboard screens and an API over these views. They need the paper engines to run inside the app
  first, which waits on the INT-005 and INT-007 adapters described in `docs/paper-trading.md`.
- Market summaries, active-stock discovery, ranked opportunities, strategy comparisons and payoffs,
  and entry and exit rationales, from the intelligence report (INT-005) and the Strategy Arena
  (INT-007) once they are merged.
- Per-user access to accounts, once the platform has user accounts.
