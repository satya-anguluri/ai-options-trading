# Unusual Whales fixtures

These files mirror the response examples in the Unusual Whales API documentation
(https://api.unusualwhales.com/docs), with a few extra rows added to test missing, null and
unreadable fields. They are not real market data. Replace or extend them with recorded responses
from the opt-in live smoke test when a subscription is available, removing anything you are not
licensed to keep in the repository.

`spot-exposures-strike-*.json`, `greeks.json` and `financials.json` follow the field names in the
documentation's examples for `/api/stock/{ticker}/spot-exposures/strike`, `/api/stock/{ticker}/greeks`
and `/api/stock/{ticker}/financials`. `greeks-without-symbols.json` drops the `*_option_symbol`
columns, which some published examples build client-side, to test matching by strike and side.
Their values are made up for the tests.

The `socket-*.json` files are websocket frames, `[channel, payload]`. `socket-price.json`,
`socket-interpolated-iv.json`, `socket-news.json` and `socket-market-tide.json` copy the examples on
the channel pages under https://api.unusualwhales.com/docs/websocket. `socket-option-trade.json`
and `socket-gex.json` copy one line each from the sample output of the provider's
`ws-multi-channel-multi-output` example. `socket-gex-strike.json` uses the documented field names
with made-up values.
