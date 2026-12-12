# Autonomous paper trading (INT-012)

Paper trading runs the whole lifecycle, from candidate to risk check, order, fill, management and
performance record, without live credentials. Everything lives in `com.aioptionstrading.paper`.

It never places a live order. The engine refuses any broker whose capabilities do not say `paper`,
and the two brokers it is meant for are the in-process `SimulatedPaperBroker` and the Alpaca paper
broker from INT-004, which only talks to Alpaca's paper host.

## One tick

`PaperTradingEngine.tick()` is one pass. `PaperTradingJob.runOnce()` runs every portfolio's tick,
first asking a simulated venue to match resting orders.

1. **Research** runs on every tick, in and out of the session (`CandidateSource.research`).
2. **Read the broker** and collect new fills and expiration settlements into the ledger.
3. **Charge operating costs** for each calendar day not yet charged, and record equity.
4. **Reconcile.** Every position must match the ledger's quantity, and no order may have an unknown
   outcome. A mismatch blocks new entries until it is explained; `adopt(symbol, by)` lets an operator
   accept a position the engine did not open.
5. **Outside the session** (weekends, holidays, before the open, after the close) the tick stops here.
6. **Exits.** `RuleExitAdvisor` sells everything at a 50% loss, at two times the take-profit, or a day
   before expiry, and sells half once at +50%. Each exit passes the risk gate as an EXIT or REDUCE.
7. **Entries**, unless the kill switch is halted or reconciliation failed: size the position, check it
   with the Capital Guardian, check `OrderEligibility`, then send it through `OrderSubmission`.
   Entries also wait while any order's outcome is unknown, and while a held contract has no recorded
   risk details (underlying, sector, greeks).

When the kill switch is halted, every tick (and the job, before the venue matches) first cancels
working entry buys. An exit cancels the contract's working buys before it sells, and a contract that
was exited is not entered again in the same tick. The risk gate sees the unfilled rest of each working
buy as exposure, at its limit price plus commission.

Every order passes the risk gate and the eligibility check first. The engine is the only path from a
candidate to the broker.

## Idempotency and restarts

Client order ids are derived from the portfolio, the candidate id and the stage: `pp-p5k-e-`, up to 20
letters and digits of the candidate id, a 16-character hash of the whole candidate id, then the stage.
Two ideas that share a readable prefix never share an id; `entryOrderId` gives it. Before sending, `OrderSubmission` asks the broker for that id and does
not send it again if the broker has it. A lost reply is looked up, not resent. Every order id is also
written to the ledger before it is sent, so after a restart the new engine collects its fills and
carries on. Running a tick twice, or the job twice, sends nothing twice.

The ledger lives in `paper_ledger_entries` (migration `V10`) through `JpaLedgerStore`. Each
`(portfolio, kind, ref)` is unique, so a fill, settlement or day's cost is recorded once.

An order whose outcome is still unknown after the lookups blocks new entries until the broker shows
it, and stays unknown across a restart, because the ledger keeps every order until it is resolved.
If the broker never shows it, check by hand and call `confirmAbsent(id, by)`. The ledger also keeps
each contract's risk details, the equity peak and each day's starting equity, so a restart neither
forgets exposure nor resets the drawdown or daily loss limits. A restarted `SimulatedPaperBroker` is
rebuilt from the ledger with `restore(ledger)`: cash, positions and id counters, with earlier orders
shown as cancelled.

## Portfolios

`PaperPortfolioConfig.small()` and `large()` are the $5,000 and $15,000 portfolios. Each has its own
paper account, ledger and engine, so they never share cash or positions.

| Setting | Meaning |
| --- | --- |
| `reinvest` | `true` sizes on current equity; `false` sizes on the starting cash at most |
| `riskPerPosition` | share of sizing capital one new position may cost (default 2%) |
| `monthlyOperatingCost` | data, model and hosting costs, charged daily against results (default $125) |
| `strategyVariant` | which strategy or Strategy Arena variant feeds the portfolio |

Candidates can be entered in up to five stages. Each stage is its own order and its own risk check,
and the next stage waits until the previous one is finished.

## Fill assumptions

`FillModel.disclosures()` lists them, and every promotion report repeats them:

- buys fill at the ask and sells at the bid, never at the mid;
- limit orders fill only when the quote reaches the limit, and only during the regular session;
- no quote, no fill;
- $0.65 commission per contract on every fill;
- optional partial fills (`maxContractsPerMatch`) to model thin markets;
- day orders expire at the close;
- contracts settle at expiration for intrinsic value in cash, at the underlying's price at the close
  even when the settlement is processed later; early assignment is not modelled;
- an order in an expired contract never fills, and a new one is refused;
- a working buy holds back its cash (its limit, or the ask for a market order) and a fill never takes
  cash below zero; a replacement is checked like a new order;
- single-leg long options only.

The simulated calendar has weekday sessions from 9:30 a.m. to 4 p.m. New York time plus the holidays
and early closes it is given. It has no built-in holiday list; the Alpaca paper broker reports the
exchange calendar itself.

## Performance record and promotion

`PerformanceLedger` keeps every order, fill, commission, settlement, operating cost and equity reading
with its time. `summary()` gives closed trades with their profit or loss (losses included), wins,
losses, commissions, operating costs, the net result after costs and the largest drawdown. Entries are
replayed in time order, the drawdown is measured on equity after operating costs, and only exchange
trading days count toward the record's length.

`PaperValidation.report(...)` judges the record against a `ValidationPolicy` (default
`paper-validation-v1`: 40 trading days, 20 closed trades, at most a 20% drawdown, a profit after all
costs). `readyForReview` only says the record meets the policy. Live trading needs its own, separate
authorization (INT-013) and nothing here turns it on.

## Scenarios

`PaperTradingScenarioTest` runs each acceptance scenario end to end: no trade, a successful trade, a
loss, a staged entry, a partial exit, a broker outage, a lost order reply, a risk rejection, partial
fills, the kill switch (exits only) and recovery (half size), research outside the session, an
unexplained position blocking entries, a restart, expiration, the two portfolios side by side,
reinvestment, operating costs and the promotion report.

## Running inside the application

`PAPER_TRADING_ENABLED=true` runs both portfolios in the application (`com.aioptionstrading.paper.app`).
It needs Unusual Whales (`UW_ENABLED=true` and `UW_API_TOKEN`) and refuses to start unless
`TRADING_MODE` is `PAPER`. In AWS, set `paper_trading_enabled` and `unusual_whales_secret_arn` in
Terraform.

- **Broker.** Each portfolio has its own `SimulatedPaperBroker`, rebuilt from its ledger at startup,
  so nothing is sent to Alpaca or any other brokerage and no brokerage keys are needed.
- **Accounts.** Each portfolio gets its own paper account, `paper-p5k` and `paper-p15k`, opened the
  first time and linked in `paper_portfolio_accounts`. Later starts use only the linked account, never
  another account with the same name. Every order's risk check is recorded against it, and its kill switch
  (`/api/v1/accounts/{id}/risk/kill-switch/halt`) stops that portfolio's entries.
- **Prices.** `UnusualWhalesQuoteSource` reads each contract's expiry chain, shared for a minute
  across contracts. The provider's bid and ask carry no time of their own, so a contract is quoted
  only if it has traded that day; one that hasn't never fills. The underlying's live price counts only
  when its last trade was in the regular session within 15 minutes. Any other moment, including an
  expiration settled five minutes after the close, uses that day's regular-session close and waits
  until the provider publishes it. On an Unusual Whales plan whose data is delayed, nothing is quoted,
  so nothing trades.
- **Restarts.** Fills are recorded in the ledger at the end of the tick that made them, so a restart
  right after a trade rebuilds the position. A deploy stops the old task before starting the new one
  when paper trading is on, so two tasks never trade the same portfolio at once.
- **Ideas.** `StrategyCandidateSource` takes the executable tickers from today's latest intraday
  market intelligence report (or the pre-market plan), at most five, and turns the Unusual Whales
  read of direction into a single long option: a call on a bullish read, a put on a bearish one,
  nothing on a neutral or unclear read. The contract is the strategy generator's pick for that type
  in its preferred expiry; when that costs more than one position may, it steps to the strike in the
  same expiry with the most delta that fits, down to 0.20. A contract that fails liquidity, a stale
  price or no IV is no idea. With no report for today there are no ideas, and the engine reports a
  no-trade.
- **Why not the ranker's modeled value.** With the zero-drift outlook the Whales read gives, every
  long call models below its cost and a long put models above it only because the drift sits below
  the risk-free rate. Gating on it would buy puts and never calls for a reason unrelated to the
  signal, so it is left out; the paper record is what tests whether the direction read earns money.
- **Calendar.** `NyseHolidays` gives the exchange's regular holidays and 1 p.m. early closes.
  One-off closures go in `paper-trading.extra-holidays`.
- **Schedule.** Every five minutes from 9 a.m. to 4:55 p.m. New York time on weekdays
  (`PAPER_TRADING_CRON`). Runs never overlap, and repeating one never sends an order twice.
- **Sizing.** `PAPER_RISK_PER_POSITION` (default 0.02) is the share of a portfolio one position may
  cost, the same 2% the Capital Guardian allows a position to lose. On $5,000 that is $100 a
  position, so many 60 to 120 day contracts are out of reach and the run says so.

Admin endpoints:

| Call | What it does |
| --- | --- |
| `GET /api/v1/admin/paper-trading` | each portfolio's record (equity, trades, wins, losses, costs, drawdown), kill switch and last 30 runs, and the latest look at each ticker |
| `POST /api/v1/admin/paper-trading/run` | runs both portfolios once now |

Both answer 409 while paper trading is off.
