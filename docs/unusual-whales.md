# Unusual Whales market data (INT-002)

The platform reads market data from Unusual Whales over REST, and can also stream it over a
websocket. Everything is off by default and needs your own API token.

## Set it up

| Variable | What it does |
| --- | --- |
| `UW_ENABLED` | `true` turns the integration on. Default `false`. |
| `UW_API_TOKEN` | Your API token. Only ever set it as an environment variable or secret, never in a file. |
| `UW_MONTHLY_REQUEST_BUDGET` | The most REST requests to send per calendar month (New York time). Set it a little under your plan's monthly allowance; leave it empty on an unlimited plan. |
| `UW_STREAM_ENABLED` | `true` connects the websocket stream at startup. Needs a plan that includes websockets. |

Starting with `UW_ENABLED=true` and no token stops startup with a message naming `UW_API_TOKEN`.

Use one token per machine. The provider drops connections when the same token streams from two
places at once.

## What the code does

| Piece | Class |
| --- | --- |
| REST client: auth headers, bounded retries with backoff (honours `Retry-After`), monthly budget, at most 3 requests in flight, path and ticker checks | `UnusualWhalesClient` |
| Normalized data with source endpoint, provider timestamp and receive time (`DataProvenance`) | `UnusualWhalesMarketData` |
| Websocket stream: joins channels, reconnects with capped backoff, rejoins, drops duplicates, reports gaps, and turns eight channels into records | `UnusualWhalesStream`, `StreamChannel` |
| Provider health (UP, DEGRADED, DOWN) on `/actuator/health` as `unusualWhales`; not part of readiness, so an outage marks data degraded without taking the service offline | `ProviderHealth`, `UnusualWhalesHealthIndicator` |
| Which endpoints your plan includes, checked live | `EntitlementProbe` |

Errors are typed: `AuthenticationFailed` (401), `NotEntitled` (403, the plan lacks the endpoint),
`InvalidRequest` (400/404/422), `QuotaExceeded` (local budget used up, or still rate limited after
retries) and `Unavailable` (server errors or no response after retries). Only rate limits, server
errors and network failures are retried.

The token is sent only in the `Authorization` header (REST) and the connection URL (websocket). It
is left out of logs, error messages, health details and `toString()`, and the tests check that.

## Normalized data

| Data | Endpoint | Platform type | Freshness taken from |
| --- | --- | --- | --- |
| Stock or ETF price state | `/api/stock/{ticker}/stock-state` | `UnderlyingQuote` | `tape_time` |
| Option quotes, Greeks, IV, volume, open interest | `/api/stock/{ticker}/option-contracts` (paged, 500 a page) | `OptionContractSnapshot` | `last_tape_time` |
| IV term structure, percentile, expected move | `/api/stock/{ticker}/interpolated-iv` | `ImpliedVolatilityPoint` | trading date close |
| Unusual options flow | `/api/option-trades/flow-alerts` and the `flow-alerts` channel | `FlowAlert` | `created_at` / `executed_at` |
| Market-wide net premium | `/api/market/market-tide` | `MarketTidePoint` | `timestamp` |
| News | `/api/news/headlines` | `NewsHeadline` | `created_at` |
| Earnings | `/api/earnings/{ticker}` | `EarningsReport` | none given |
| Economic events, FOMC, Fed speakers | `/api/market/economic-calendar` | `EconomicEvent` | none given |
| Gamma, delta, charm and vanna exposure by strike | `/api/stock/{ticker}/spot-exposures/strike` (paged, 500 a page, read until an empty page) | `StrikeExposure`, `GreekExposure` | each strike's `time` |
| Charm and vanna per contract | `/api/stock/{ticker}/greeks` (one expiry), joined onto the chain by option symbol, or by strike and side when a row has no symbol | `OptionContractSnapshot.charm()`, `vanna()` | the Greeks row's market date, in `charmVannaProvenance` |
| Income, balance sheet, cash flow and reported EPS | `/api/stock/{ticker}/financials` | `CompanyFinancials` | none given |

### Streamed channels

`stream.subscribe(StreamChannel.PRICE, "SPY", quote -> ...)` joins `price:SPY` and delivers each
message as a record instead of raw JSON. Pass a null ticker for the whole channel. A message
missing its required fields is skipped and counted in `unreadableRecords()`.

| Channel | `StreamChannel` | Platform type | Freshness taken from |
| --- | --- | --- | --- |
| `price`, `price:TICKER` | `PRICE` | `UnderlyingQuote` (last price and session volume only) | `time` |
| `option_trades`, `option_trades:TICKER` | `OPTION_TRADES` | `OptionTrade`, with the side from its tags | `executed_at` |
| `flow-alerts` | `FLOW_ALERTS` | `FlowAlert`, as from REST | `executed_at` |
| `gex`, `gex:TICKER` | `GEX` | `TickerExposure` (per 1% move, by open interest, volume and side) | `timestamp` |
| `gex_strike`, `gex_strike:TICKER` | `GEX_BY_STRIKE` | `StrikeExposure`, as from REST | `timestamp` |
| `interpolated_iv`, `interpolated_iv:TICKER` | `INTERPOLATED_IV` | `ImpliedVolatilityPoint`, without a percentile | arrival, for today's date; otherwise the date's close |
| `market_tide` | `MARKET_TIDE` | `MarketTidePoint` | `timestamp` |
| `news` | `NEWS` | `NewsHeadline` | `timestamp` |

The stream labels its side-split exposure `_ask_vol` and `_bid_vol` where REST uses `_ask` and
`_bid`. Interpolated IV is the same data over both, with the same horizons (1 to 365 days, which
the provider's websocket documentation calls trading days), so `WhalesSignalPolicy.targetDays`
means the same either way. Other
channels, such as quotes, greeks, SEC filings and futures, still arrive as raw messages through
`subscribe(channelName, listener)`.

A value with no provider timestamp counts as stale (`DataProvenance.isStaleAt`), because its
freshness cannot be shown.

## Verified, assumed and missing

**Verified against the provider's documentation** (October to December 2026): the base URL, the
`Authorization: Bearer` and `UW-CLIENT-API-ID` headers, the endpoint paths and fields above, the
403 code `api_feature_access_required`, and the websocket URL, join message and frame format.

**Not yet verified against live responses.** The tests use fixtures built from the documentation's
examples (`src/test/resources/fixtures/unusualwhales`). Run the live smoke test once you have a
token and update the fixtures and this page with what it finds:

```bash
UW_LIVE_SMOKE_TEST=true UW_API_TOKEN=... mvn -B verify -Dit.test=UnusualWhalesLiveSmokeIT
```

It reads SPY's price, then calls each endpoint once and prints whether your plan includes it. It
uses about a dozen requests and never runs in CI.

Exposure by strike: each strike carries the price and time of its own last recalculation, so
strikes in one profile can differ by hours. `GreekExposure` gives exposure by open interest, by
volume and directionally (ask plus bid). A total is null when a side is missing, and the profile's
totals leave such strikes out rather than count them as zero. A profile with `complete` false
stopped at the page cap and its totals are short.

**Plan entitlements, from the provider's documentation** (check the pricing page; the code does not
assume any plan):

- Websocket streaming needs the API Advanced plan or above.
- Gamma exposure (`spot-exposures`, `greek-exposure`) and predictions need API Basic or above.
- Options Starter caps requests per month. Basic and Advanced allow 3 requests at a time.

**Gaps, not built yet:**

- **MCP.** The provider's MCP server is for AI assistants to query the same data. The platform uses
  REST directly, so there is no MCP adapter in the service. An assistant can be pointed at the MCP
  server separately, with its own token.
- **Exposure and fundamentals fields.** Gamma exposure, financials and charm/vanna follow the
  documentation's examples. Check them against live responses with the smoke test; the gamma
  exposure endpoint needs API Basic or above.
- **Streamed fields.** The channel readers follow the documentation's channel pages and the
  provider's published sample output. Check them against a live stream, which needs API Advanced.
- **AWS.** Set `unusual_whales_secret_arn` in Terraform to a secret holding `{"token": ...}`; the task reads it as `UW_API_TOKEN`. See `infra/terraform/README.md`.
- **Measured benefit.** The trial below shows how Unusual Whales changes each pick. Measuring
  whether that made money needs the outcomes that paper trading (INT-012) will record.

## Using it in strategy evaluation

`UnusualWhalesStrategyInputs.load(ticker, maxChainPages, flowLookback)` reads a ticker's price,
option chain, IV term structure and recent flow alerts, about four requests plus one per extra
page of 500 contracts. It returns:

- **A chain snapshot** for `CandidateGenerator` (`UnusualWhalesChainMapper`). It keeps one root:
  the ticker's own by default, or its weekly root through `load(ticker, root, ...)`, such as SPXW
  for SPX. SPX monthlies settle on the morning's opening prints and SPXW on the afternoon close,
  and the payoff model assumes one settlement price per date, so the two are never mixed.
  Contracts on other roots, and contracts without a two-sided quote (including a zero bid), are
  left out and counted. A price with no provider time is dated by when it arrived, and says so.
- **Freshness** (`InputFreshness`). IV points older than 4 days past their close, and flow alerts
  outside the lookback or with no time, are left out before the signals are read. A price older
  than 15 minutes, or with no tape time, makes `Inputs.fresh()` false; do not rank on it. Each
  reason is listed in `Inputs.stale()`, and the price and IV provenance are kept on the inputs.
  Research outside market hours should pass a longer price limit on purpose.
- **Signals** (`WhalesSignals`): a `MarketRegime` and an `Outlook`, each with the evidence behind
  it. Volatility is high or low from the IV percentile at 30 days. Direction comes from flow:
  calls bought at the ask and puts sold at the bid count as bullish, the reverse as bearish. Too
  few alerts or too little premium leaves direction unclear instead of guessing. The outlook uses
  30-day IV with zero drift, because flow shows positioning, not a forecast. The thresholds are in
  `WhalesSignalPolicy` and are starting points for the trial to tune.

`SignalTrial` ranks the same candidates twice: a baseline with no direction, normal volatility
and the chain's own at-the-money IV, and an arm with the signals. The `Comparison` records both
picks, whether the choice changed, the strategy types each arm allowed that the other rejected,
and the evidence. Store it with each decision so realized results can later be compared. Nothing
here places or changes an order.

## Licensing and retention

The provider's terms say API plans are for personal use and that redistribution is not allowed;
commercial use needs a business plan. Do not commit recorded responses beyond small test fixtures,
and do not expose this data through the platform's own API to anyone else. The provider does not
resend websocket messages missed during a disconnect, so the stream reports each gap and callers
should backfill over REST.
