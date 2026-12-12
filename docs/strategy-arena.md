# Historical validation and Strategy Arena (INT-007)

`arena.StrategyArena` replays strategies over daily point-in-time history and compares them under
the same data, costs and capital. Every figure is a simulation (`BACKTEST`) and is labelled so it
cannot be confused with paper or live results.

## Controls against bias

- **No look-ahead.** A strategy only sees a `PointInTimeView` of the current day and earlier. It
  decides after the close and is filled at the next day's quotes, never at a price it already saw.
- **Survivorship.** Each `MarketDay` lists the universe as it was that day, so names that later
  disappear can still be traded before they do. A dataset that cannot promise this sets
  `pointInTimeUniverse=false`, and the report says its results may carry survivorship bias.
- **Out of sample.** Entry and exit styles are chosen on a training window (default 120 trading
  days) by expectancy after costs and scored only on the next, unseen window (default 40), rolling
  forward. The out-of-sample replay ends on the last test window's final day, and the account is
  funded from the first test day, so training history only warms up indicators and costs no
  capital. Whole-period results for every style are shown for comparison and never used for promotion.
- **Reproducible.** The run key is a SHA-256 of the engine version, the dataset's fingerprint and the
  settings. `ArenaService` stores each run under its key (V9) and returns the stored run when asked
  again; if two requests race, the one whose insert loses reads back and returns the stored run.

## What is compared

Entries: single, staged (a third a day), averaging down, averaging up, adaptive (scaled by
confidence). Exits: fixed target, trailing, partial, adaptive (when the idea is invalidated). Every
style also has the stop, a holding limit and an exit before expiry.

| Portfolio | Status |
| --- | --- |
| A technical rules | 5-day against 20-day average; buys a near-the-money call or put |
| B Option Omega | Not run: Option Omega backtests on its own engine (INT-003) and gives no per-day signals to replay |
| C Whales | Runs when the dataset has the Unusual Whales read as published each day |
| D AI adaptive | Not run: there is no stored AI research for past dates, and asking a model now would leak later knowledge |
| E combined | Trades only when A and C agree |

Scenarios: $5,000 and $15,000, each in fixed-capital mode (sized from the starting capital) and
reinvesting mode (sized from current equity).

## Costs and fills (defaults)

$0.65 a contract each side, 1% slippage on top of paying the ask or hitting the bid, and $250 a
month for data, cloud and AI, charged every calendar day once the account is funded. Orders with no
quote the next day are dropped and counted. Contracts still open on their expiry date settle that
day at intrinsic value from the underlying's close, without commission; a sale placed early
because expiry is near pays commission like any sale. A position with no quote on the last day is
written off at zero rather than sold at an old price, and any write-off blocks promotion. All of
this is in `Assumptions`.

## Reported

Trades, win rate, net P&L, expectancy before and after operating costs, drawdown, Sharpe, Sortino,
longest losing streak, turnover (both sides, including the final sale), fees, operating costs,
unfilled orders, positions written off, and a small-sample flag under 30 trades.

## Promotion

`PromotionCriteria` (`promotion-v1`): at least 30 out-of-sample trades, positive expectancy after
costs, drawdown at most 25%, Sharpe at least 0.5 and no position written off. Meeting it means the contestant may move to
**paper** trading; nothing promotes to live. There is no daily profit target to optimize.

## Data

`HistoricalDataset` can be loaded from JSON (it is a plain record) or generated with
`SyntheticDataset`, which is always labelled synthetic and only tests the machinery. Real
point-in-time option history is not wired yet: Unusual Whales has historical chain endpoints that
need mapping and checking against your plan's entitlements, and the daily Whales reads would need to
be recorded going forward (the intelligence reports from INT-005 can provide that).
