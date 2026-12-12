# Market intelligence (INT-005)

Produces a pre-market plan, intraday updates and a post-market review from Unusual Whales data,
with optional AI research that must cite the evidence it uses. Nothing here places orders: a brief
marked executable may only be passed to candidate generation, which still prices deterministically
and goes through the Capital Guardian.

## How a report is made

1. **Pool.** The seed tickers (`intelligence.seeds`) plus every ticker with flow alerts in the last
   24 hours, up to `INTELLIGENCE_POOL_SIZE` (default 40). The pool changes with activity, so the
   universe is not a fixed list.
2. **Rank** (`discovery.UniverseRanker`, policy `discovery-v1`). Floors on share volume, option
   volume, open interest and near-the-money median spread exclude thin names, with reasons. The rest
   are scored by percentile on option volume (30%), open interest (30%), tighter spread (25%) and
   flow activity (15%). A missing metric earns no credit and is listed. Ties break by ticker.
3. **Snapshot** (`IntelligenceSnapshot`). Quote, IV term structure, flow alerts, news, nearby
   earnings, the coming week's economic events and market tide become evidence items with stable ids.
   Items received after the snapshot time are refused. The snapshot's SHA-256 is stored with the
   report.
4. **Deterministic read.** `WhalesSignals` gives direction (from flow positioning) and volatility
   (from IV percentile). Direction is shown as context and never decides executability.
5. **Research** (optional). One prompt per ranked ticker lists only that ticker's evidence and the
   market-wide items. `GroundedResearchParser` keeps a claim only if it cites snapshot ids, removes a
   bullish or bearish stance that rests only on flow or has no invalidation condition, and caps
   confidence at the strongest surviving claim. A model failure gives `UNAVAILABLE` research and the
   report still runs.
6. **Executable check** (`intelligence-v1`). A brief is executable only if it has a fresh quote
   (15 minutes intraday, 18 hours before the open) and IV no older than 4 days, and the phase is not
   post-market. Each blocker is listed.
7. **Review.** The post-market report compares each pre-market stance with the close: agreed,
   disagreed, no stance or unknown. Misses are stored like hits.

Reports are stored in `intelligence_reports` (V8) with the snapshot they used.

## Settings

| Variable | Default | Meaning |
| --- | --- | --- |
| `UW_ENABLED` | false | Reports need Unusual Whales; without it the service is not created |
| `INTELLIGENCE_POOL_SIZE` | 40 | Most tickers priced per run (2 requests each, 3 more per ranked ticker) |
| `INTELLIGENCE_SCHEDULE_ENABLED` | false | Run 8:30, every 30 minutes 10:00 to 15:30, and 16:30 New York time on weekdays |

Market holidays are not skipped yet; a holiday run only produces non-executable briefs because the
prices are stale. A session calendar comes with paper trading (INT-012).

## Adding a research model

No model is configured, so research reads "unavailable". To add one, define a `ResearchModel` bean.
With Spring AI (for example the Bedrock Converse starter), the adapter is short:

```java
@Bean
ResearchModel bedrockResearch(ChatModel chat) {
    return new ResearchModel() {
        public String modelId() { return "bedrock:<model id and version>"; }
        public boolean available() { return true; }
        public String complete(ResearchPrompt p) {
            try {
                return chat.call(new Prompt(List.of(new SystemMessage(p.system()), new UserMessage(p.user()))))
                        .getResult().getOutput().getText();
            } catch (RuntimeException e) {
                throw new ResearchModelException("Model call failed", e);
            }
        }
    };
}
```

That needs AWS credentials with Bedrock model access, which is the account owner's decision. Test it
against stored snapshots before relying on it.

## Not done yet

- A read API and dashboard view (INT-014).
- Technical indicators and price history as evidence items (the categories exist; Unusual Whales
  endpoints for them are not mapped yet).
- Holiday calendar.
