# ai-options-trading

A private, risk-controlled options research and paper-trading platform. It is built on Spring Boot,
MySQL and AWS, and is designed so every decision, order and dollar can be traced and replayed.

> **Scope.** This code base does not place live trades. Paper validation comes first, and live
> trading needs its own recorded authorization (see issue INT-013). A runtime starts in `PAPER`
> mode by default and refuses to start if live credentials are present.

## What is here (INT-001 foundation)

| Area | What it provides |
| --- | --- |
| Application | Spring Boot 3.5 on Java 21, versioned REST API under `/api/v1` |
| Data | MySQL 8.4 schema managed by Flyway (`src/main/resources/db/migration`), validated by Hibernate at startup |
| Domain model | Accounts, instruments, option contracts (OCC symbols), market snapshots, strategies and legs, decisions, orders and legs, fills, positions, cash ledger, performance snapshots, and a placeholder for future contributions/units/NAV |
| Money | `BigDecimal` everywhere (`DECIMAL(19,4)`, averages at `DECIMAL(19,6)`), never floating point; all timestamps in UTC |
| Isolation | Every decision, order, fill, position and cash entry carries `account_id` and is always queried by it |
| Paper vs live | Separate `trading.paper.*` and `trading.live.*` settings and environment variables, enforced by `TradingEnvironmentGuard` |
| Operations | Actuator health with liveness/readiness probes and a `tradingMode` component, request ids on every response, JSON (ECS) logs in AWS |
| AWS | Terraform in `infra/terraform`: VPC, ALB (HTTPS only), ECS Fargate, RDS MySQL with encrypted storage and automated backups, ECR, Secrets Manager, CloudWatch logs and alarms |
| CI | GitHub Actions: unit and application tests, Flyway migrations against a real MySQL container, Docker image build, Terraform format and validate |

## Market data

Unusual Whales market data (REST and websocket) is off by default. See
[docs/unusual-whales.md](docs/unusual-whales.md) for setup, what is normalized and what is still a gap.

## Brokerage

Alpaca paper trading is off by default and can never reach a live account. See
[docs/brokerage.md](docs/brokerage.md) for setup, what is read, how orders are checked and
reconciled, and what is not supported.

## Run it locally

Prerequisites: Java 21, Maven 3.9+, Docker.

```bash
docker compose up -d                                   # local MySQL 8.4 on 127.0.0.1:3306
mvn spring-boot:run -Dspring-boot.run.profiles=local    # applies migrations, starts on :8080
```

Try it:

```bash
curl -s localhost:8080/actuator/health
curl -s localhost:8080/api/v1/system
curl -s -X POST localhost:8080/api/v1/accounts -H 'Content-Type: application/json' -d '{"name":"Paper 5k"}'
curl -s localhost:8080/api/v1/accounts/1
curl -s localhost:8080/api/v1/accounts/1/positions
curl -s localhost:8080/api/v1/accounts/1/orders
curl -s localhost:8080/api/v1/accounts/1/cash
```

## Tests

```bash
mvn verify
```

* Unit tests cover money arithmetic, OCC symbols, position accounting (averaging, partial exits,
  shorts, flips, fees), the order state machine, and the paper/live guard.
* `ApplicationIntegrationTest` boots the whole application on in-memory H2 (MySQL mode) with the
  real migrations and exercises the API and every table, including account isolation.
* `MySqlMigrationIT` applies the migrations to a real MySQL 8.4 container and validates the
  schema. It needs Docker; it is skipped locally without Docker and required in CI.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | local MySQL | Database connection |
| `TRADING_MODE` | `PAPER` | `PAPER` or `LIVE` |
| `TRADING_PAPER_BROKER_KEY_ID`, `TRADING_PAPER_BROKER_SECRET` | empty | Paper brokerage credentials |
| `TRADING_LIVE_ENABLED` | `false` | Explicit opt-in a `LIVE` runtime requires |
| `TRADING_LIVE_BROKER_KEY_ID`, `TRADING_LIVE_BROKER_SECRET` | empty | Live credentials; a `PAPER` runtime refuses to start if these are set |

Profiles: `local` (docker-compose MySQL) and `aws` (ECS deployment, JSON logs). Credentials are
never committed; in AWS they come from Secrets Manager.

## Data model notes

* **Reference data** (instruments, option contracts, market snapshots) is shared and append-only.
  Each snapshot keeps the provider's `as_of` time and the time it was captured, so stale data can
  be detected and decisions replayed.
* **Option contracts** are identified by their OCC symbol and store their own multiplier instead of
  assuming 100.
* **Positions** follow simple, explicit rules: buys in the same direction move the average price;
  reductions realize P&L at `(exit - average) x quantity x multiplier`; fees are charged to realized
  P&L when they occur.
* **Cash** is an append-only ledger. Balances are sums of entries; `settles_on` separates settled from
  unsettled cash. Trading and settlement dates use New York time.
* **Orders** carry a unique `client_order_id` (the idempotency key for brokers). An `UNKNOWN`
  outcome must be reconciled with the broker before anything is retried.
* **Performance snapshots** are labelled `BACKTEST`, `PAPER` or `LIVE` and are never mixed.
* **Future phases**: `accounts.owner_type` supports `ENTITY`, and `capital_contributions` has room
  for units and NAV. Nothing writes to it yet, and there is no investor onboarding.

## AWS deployment

See [infra/terraform/README.md](infra/terraform/README.md).

## Backlog

The platform backlog is tracked as GitHub issues INT-001 to INT-015. Later stories build on this
foundation (provider integrations, strategy evaluation, Capital Guardian risk engine, paper
trading, reporting, security and auditing).
