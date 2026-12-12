# Audit evidence and governance (INT-015, part 2)

## Evidence

`audit.EvidenceService` keeps an append-only record of what the platform saw and decided:
data snapshots, prompts and model versions, strategy and policy versions, approvals, risk and
governance decisions, broker requests and responses, and fills (`EvidenceKind`).

- **Append only.** `EvidenceRepository` exposes no update or delete, and every column is
  `updatable = false`. A mistake is fixed with `correct(entryId, payload, reason, by)`, which adds a
  `CORRECTION` entry pointing at the original. The original stays exactly as it was.
- **Hash chained.** Each entry stores the previous entry's hash and its own SHA-256 over every stored
  field. `evidence_chain_head` holds the newest hash and the count, and is locked while appending so
  entries are never chained in parallel. `verify()` walks the whole chain and reports the first entry
  that was edited, removed or reordered, and also notices when the newest entries were deleted.
- **Redacted before storing.** `Redactor` replaces fields whose names look sensitive (token, secret,
  password, authorization, api key, account or card number, and so on) and masks bearer tokens,
  platform `aot_` tokens and 12 to 19 digit numbers inside any text. The paths it changed are stored
  with the entry, so a reader knows something was removed.
- **Same transaction.** `record` joins the caller's transaction, so a decision and its evidence are
  committed together or not at all.

The hash chain shows tampering; it does not prevent someone with database write access from
rebuilding the whole chain. For that, export `verify()` results or the head hash to a separate store
(for example a write-once S3 bucket) on a schedule. That is not built yet.

## Governance (Capstead)

Capstead's API has not been verified, so it is not called. `GovernanceGateway` is the adapter
boundary, and `StubGovernanceGateway` stands in and says so in every verdict.

`GovernanceService.review(request, by)` puts a decision to the gateway, records the outcome as
`GOVERNANCE_DECISION` evidence, and decides whether it may proceed. It fails closed:

| Situation | New risk (ENTER, ADD, ROLL, ...) | EXIT or REDUCE |
| --- | --- | --- |
| Gateway rejected | Blocked | Allowed |
| Required, and gateway unavailable or threw | Blocked | Allowed |
| Required, and only the stub approved | Blocked | Allowed |
| Required, and a real gateway approved | Allowed | Allowed |
| Not required (paper default) | Allowed, with the reason recorded | Allowed |

Exits and reductions are never blocked, because trapping risk is worse than skipping review.

Governance is required when `GOVERNANCE_REQUIRED=true`, and **always** while live trading is
enabled, whatever the setting. `GOVERNANCE_STUB_MODE=APPROVE_ALL` lets paper testing exercise the
approved path; it never counts while governance is required.

### Adding the real Capstead adapter

1. Confirm Capstead's actual API, authentication and contract (needs access from the account owner).
2. Implement `GovernanceGateway` as a bean; the stub then steps aside (`@ConditionalOnMissingBean`).
3. Return `UNAVAILABLE` for timeouts and errors rather than throwing, and put Capstead's review id in
   `reference` so the evidence links to it.
4. Add a deterministic fixture test and an opt-in authenticated check, as for the other providers.

## Not done yet

- Wiring `GovernanceService` and evidence recording into the order path (planned with paper
  trading, INT-012), so every broker request and fill is recorded automatically.
- An API to read evidence and run `verify()`.
- Off-database anchoring of the chain head.
- Backup and restore runbooks (INT-015 part 3).
