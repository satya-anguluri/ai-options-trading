# Alpaca paper fixtures

Hand-written responses shaped from Alpaca's trading API reference (field names, string-encoded
numbers, statuses and paths as documented). They are not captured from an account: ids,
account numbers and amounts are made up. No keys appear anywhere.

| File | Endpoint |
|---|---|
| account.json | GET /v2/account |
| positions.json | GET /v2/positions |
| contract-aapl-call.json | GET /v2/options/contracts/{symbol} |
| order-single-new.json | POST /v2/orders, one leg |
| order-mleg-partial.json | GET /v2/orders/{id}?nested=true, a two-leg spread part filled |
| order-mleg-filled.json | the same spread, filled |
| orders-open.json | GET /v2/orders?status=open |
| fills-parent.json, fills-leg-1.json, fills-leg-2.json | GET /v2/account/activities/FILL?order_id=... |
| activities-nta.json | GET /v2/account/activities?category=non_trade_activity |
| clock.json | GET /v2/clock |
| calendar.json | GET /v2/calendar (includes the day after Thanksgiving, an early close) |
| contracts-page-1.json, contracts-page-2.json | GET /v2/options/contracts, two pages |
| error-insufficient-bp.json | 403 body for an order refused for buying power |
