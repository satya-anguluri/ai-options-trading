# Option Omega research (INT-003)

Packages `com.aioptionstrading.research` (provider neutral) and `research.optionomega`.

## What it does

- `BacktestRequest` holds everything that affects a result: strategy family, underlying, dates,
  strategy parameters, commission, slippage and starting capital. It has one canonical JSON form
  (sorted keys, ISO dates, plain decimals) whose SHA-256 is the experiment key.
- `ExperimentService.run` routes the request, then stores an `ExperimentRecord` in
  `research_experiments` (migration V5) for every run, including runs that could not happen: the
  exact request, the capabilities it was judged against, the request reference, normalized figures,
  the provider's raw result and the reasons. `rerun(id)` runs a stored request again under the same
  key.
- `ResearchRouter` sends a request to Option Omega when its checked capabilities cover the strategy
  and date range, otherwise to the fallback. The default fallback (`UnavailableFallback`) produces no
  result and says so. Plug in a quantitative engine by defining a `ResearchProvider` bean named
  `researchFallback`. No path makes up a number: a figure the provider did not return stays empty.
- Outcomes are `COMPLETED`, `UNSUPPORTED`, `UNAVAILABLE` or `FAILED`.

## Talking to Option Omega

`McpClient` speaks MCP over streamable HTTP: `initialize`, `tools/list` and `tools/call`, with JSON
or event-stream replies and the server's session id. Each call carries a reference (`rr-<uuid>`) as
its JSON-RPC id and in `_meta.requestReference`, and the same reference is stored on the experiment,
so a run can be matched to the provider's logs.

Nothing about the server's tools is assumed. `OptionOmegaProvider.discover()` lists the tools and
checks that:

1. a backtest tool is configured and the server lists it, and
2. every argument that tool requires is one this adapter fills (after renaming).

Only then does it offer the strategy families the operator has marked as verified. The listing is
cached for an hour.

The adapter fills `strategy`, `underlying`, `startDate`, `endDate`, `parameters`,
`commissionPerContract`, `slippagePerContract`, `startingCapital` and `requestReference`, renamed by
`argument-names` and cut down to the properties the tool's schema declares. Figures are read from the
tool's structured output, or from its text when that is JSON, under common names (`trades`,
`winRate`, `netProfit`/`pnl`, `maxDrawdown`, `cagr`, `sharpe`).

## Setup

| Variable | Meaning |
| --- | --- |
| `OPTION_OMEGA_ENABLED` | `true` to connect; off by default |
| `OPTION_OMEGA_MCP_URL` | the MCP endpoint, https only |
| `OPTION_OMEGA_MCP_TOKEN` | access token; only ever read from the environment or a secret mapped to it |
| `OPTION_OMEGA_BACKTEST_TOOL` | tool name, as listed by the server |
| `OPTION_OMEGA_VERIFIED_STRATEGIES` | comma separated `StrategyKind` names you have checked |
| `OPTION_OMEGA_MONTHLY_CALL_BUDGET` | most tool calls per month, empty for no local cap |

Enabling without an https URL or a token stops startup with a message naming the variable. Calls
time out after 120 seconds by default (`integrations.option-omega.request-timeout`).

### Verifying capabilities

1. List the tools with the opt-in check, which runs no backtest:
   `OPTION_OMEGA_LIVE_CHECK=true OPTION_OMEGA_MCP_URL=... OPTION_OMEGA_MCP_TOKEN=... mvn -B verify -Dit.test=OptionOmegaLiveCatalogIT`
2. Pick the backtest tool and set `OPTION_OMEGA_BACKTEST_TOOL`; map argument names if they differ.
3. Run one small backtest per strategy family, compare it with the same test in Option Omega's own
   site, and only then add that family to `OPTION_OMEGA_VERIFIED_STRATEGIES`. Record the coverage
   dates and datasets the provider documents in `coverage-start`, `coverage-end` and `datasets`.

## Licensing

Check that your Option Omega plan and terms allow programmatic access and storing results before
enabling this. This code does not buy a subscription or accept terms. Stored raw results are capped
at 60,000 characters per run and marked when cut.

## Not yet confirmed

Whether Option Omega offers an MCP server, and its tool names and argument shapes, have not been
verified here: no account or endpoint was available. Every test uses an in-memory fake server.
