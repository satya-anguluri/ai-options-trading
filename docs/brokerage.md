# Brokerage integration (INT-004)

The platform talks to a brokerage through one interface, `Broker`. The first implementation is
Alpaca's **paper** trading environment. Nothing in this code can reach a live account: the Alpaca
broker only ever connects to `https://paper-api.alpaca.markets`, only reads the paper keys, and
refuses to start in a live runtime. Live execution stays a separate, separately authorized story
(INT-013).

## Set it up

| Variable | What it does |
| --- | --- |
| `ALPACA_ENABLED` | `true` turns the Alpaca paper broker on. Default `false`. |
| `TRADING_PAPER_BROKER_KEY_ID` | Your Alpaca **paper** key id. Set it as an environment variable or secret, never in a file. |
| `TRADING_PAPER_BROKER_SECRET` | Your Alpaca **paper** secret key. Same rule. |
| `TRADING_PAPER_BROKER_BASE_URL` | Leave empty. If set, it must be exactly `https://paper-api.alpaca.markets`. |

Startup stops with a clear message if `ALPACA_ENABLED=true` and any of these hold:

- `TRADING_MODE` is `LIVE`, or `TRADING_LIVE_ENABLED` is `true`;
- the address is anything other than the paper host over https (`https://api.alpaca.markets`,
  `http://...`, another host, a port, a path);
- either paper key is missing. Live keys are never read.

## What the code does

| Piece | Class |
| --- | --- |
| Broker interface: account, positions, orders, fills, option events, clock, calendar, contracts | `Broker` |
| What a broker supports, and what it does not | `BrokerCapabilities` |
| Alpaca paper implementation | `AlpacaPaperBroker` |
| HTTP client: Alpaca's key headers, pacing under 200 requests a minute, retries for reads and cancels, no blind retries for orders | `AlpacaClient` |
| Checks an order against permissions, coverage, buying power and the market clock before it is sent | `OrderEligibility` |
| Sends an order at most once, and reconciles when the outcome is unknown | `OrderSubmission` |
| Moves a platform `TradeOrder` through its lifecycle to match the broker | `OrderSync` |

### What is read

| Data | Alpaca endpoint | Notes |
| --- | --- | --- |
| Equity, cash, buying power, options buying power | `GET /v2/account` | Alpaca does not report settled cash, so `settledCash` is empty. |
| Options permissions | `GET /v2/account` | `options_trading_level` (what the account can trade now) and `options_approved_level`, mapped to `OptionsLevel` 0 to 3. |
| Positions | `GET /v2/positions` | Quantities are signed (short is negative). Positions carry no multiplier, so each option's multiplier is read from `GET /v2/options/contracts/{symbol}`. Fractional shares round down. |
| Orders | `GET /v2/orders`, `/v2/orders/{id}`, `/v2/orders:by_client_order_id` | Multi-leg orders are read with `nested=true` so each leg order and its fills are visible. Open orders are listed for options only (`asset_class=us_option`), so share or crypto orders in the same account, which can have fractional quantities, are left out. |
| Fills | `GET /v2/account/activities/FILL?order_id=...` | Read for the order and each leg order, paged, each execution counted once. Partial fills carry cumulative and remaining quantity. |
| Exercises, assignments, expiries | `GET /v2/account/activities?category=non_trade_activity` | `OPASN`, `OPEXP`, `OPTRD` and exercise, which Alpaca's docs spell both `OPEXC` and `OPXRC`; both are accepted. |
| Market clock and calendar | `GET /v2/clock`, `GET /v2/calendar` | Session times in New York time, early closes flagged. |
| Contracts and multipliers | `GET /v2/options/contracts` | All pages, with exercise style and the contract's own multiplier. |

Quotes and chains come from Unusual Whales (see [unusual-whales.md](unusual-whales.md)); the broker
supplies the contract list, with each contract's multiplier and whether it is tradable there.

### Orders

- **Single leg:** market or limit, day or good-till-cancelled, with `position_intent`
  (`buy_to_open`, `sell_to_close` and so on).
- **Several legs (up to 4):** sent as one `order_class=mleg` order. The limit is the net price per
  unit, positive for a debit and negative for a credit.
- **Replace:** single-leg orders only, under a new client order id. The old order ends as
  `replaced` (mapped to cancelled); its replacement is a new order.
- **Cancel:** returns false when the order can no longer be cancelled.

Alpaca statuses map onto the platform's lifecycle: working states (`new`, `accepted`,
`pending_new`, `done_for_day`, `pending_replace` and the rare ones) become submitted, or partly
filled if anything has filled; `filled`, `canceled`, `expired`, `rejected` and `pending_cancel`
map one to one; `replaced` becomes cancelled; anything new becomes unknown and is reconciled.

### Never placing an order twice

Every order carries a client order id. `OrderSubmission`:

1. looks the id up first, and returns the broker's order without sending if it is already there;
2. checks it with `OrderEligibility` against the account, positions, working orders and market
   clock read from the broker just then, and sends nothing if it fails;
3. sends it once. A timeout, network error or 5xx on a send is **not** retried, because the order
   may have arrived. A success reply that is empty or can't be read counts as unknown too. A 429
   is retried, since the broker turned the request away;
   A 429 waits out the broker's `Retry-After` even when that is longer than the backoff cap;
4. after an unknown outcome, looks the id up a few times with a pause (an interrupt during the
   pause still reports the outcome as unknown);
5. if it still isn't there, leaves the order unknown and sends nothing. Alpaca advises against
   resending after a timeout. The id is remembered as unknown, so calling `submit` again only
   looks it up and never sends, until `confirmAbsent` records that resending is safe; the resend
   always uses the same id. That memory is in-process only, so whatever keeps orders in the
   database must also keep the unknown state there and reconcile on start-up.

### Checks before an order is sent

`OrderEligibility` refuses an order, listing every reason, when:

- the account can't trade, or options are off;
- buying to open needs level 2; selling to open needs level 1 and must be covered (calls by shares
  held that are not already covering a held short call or a working sell-to-open call order, puts
  by options buying power for the strike);
- several legs need level 3, at most 4 legs, one underlying, no contract twice, ratios with no
  common factor, and every short leg covered by a long leg of the same right in the same order
  that expires no earlier;
- closing needs a position on the right side with enough contracts not already reserved by
  working orders (Alpaca's `qty_available`);
- a contract looks adjusted (a root ending in a digit, or a held position whose multiplier is not
  100), since the checks assume 100-share contracts;
- a debit exceeds options buying power;
- it is a market order while the market is closed, opens a position in a contract expiring today
  after 3:30 p.m. New York time, or names an expired contract.

The broker still runs its own checks; these come first so the platform never sends an order it
shouldn't.

## Not supported

`AlpacaPaperBroker.capabilities()` lists these, and the code refuses them rather than guessing:

- live trading;
- settled cash (not in Alpaca's account data);
- replacing a multi-leg order (cancel it and send a new one);
- stop, stop-limit and trailing-stop option orders;
- extended-hours options trading;
- exercise and do-not-exercise instructions;
- share legs inside a multi-leg order;
- option quotes from Alpaca's market data (Unusual Whales supplies them);
- streaming order updates. Order state is polled and reconciled; the `trade_updates` stream is a
  follow-up.

## Adding Interactive Brokers

Implement `Broker`, map its permissions onto `OptionsLevel`, and declare its limits in
`BrokerCapabilities` from its own documentation (leg limit, replace support, settled cash, request
rate). `OrderEligibility`, `OrderSubmission` and `OrderSync` work unchanged.

## Tests

Everything runs offline against fixtures shaped from Alpaca's API reference
(`src/test/resources/fixtures/alpaca`). `AlpacaPaperLifecycleTest` replays one spread end to end:
read the account, check the order, send it, lose the reply, reconcile, follow it to filled, read
its fills.

To check your own paper account (reads only, places no orders):

```
ALPACA_PAPER_SMOKE_TEST=true TRADING_PAPER_BROKER_KEY_ID=... TRADING_PAPER_BROKER_SECRET=... \
  mvn -B verify -Dit.test=AlpacaPaperSmokeIT
```
