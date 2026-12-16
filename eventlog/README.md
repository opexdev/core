# Event Log financial capture

## Sources

- `richTrade`: the authoritative financial execution source, stored once in `opex_rich_trades` with the full Accountant payload and Kafka source position.
- `accounting_transactions`: actual wallet transfers, including trade settlements, fees, referrals and rewards. Financial-action UUIDs link settlements and fees to executions.

For new matching trades, `RichTrade.executionReference` equals `AccountingTransactionEvent.operationId` on both settlement transfers and both fee transfers. Accountant persists this reference on financial actions and preserves it through processing, retries, archival, and HTTP/Kafka Wallet requests. Each movement retains its own `financialActionId` and `walletTransactionRef`. Fee transfers use `type=FEE` and `recordRole=FEE_SETTLEMENT` on `accounting_transactions`; no dedicated fee topic is required. Older actions may have no operation reference.
- `swap`: one complete OTC conversion stored in `opex_swaps`; customer OUT/IN views are derived when read.
- `deposit` and `withdraw_request`: full immutable lifecycle snapshots in `opex_funding_operations`, separate from wallet movements.
- Order events, raw Kafka archival and dead letters retain their audit and operational roles.

Matching `TradeEvent` messages no longer have a separate typed consumer/table writer here. Raw archival can retain their original payloads. Existing legacy database tables are not dropped or backfilled.

## Structure

- `eventlog-core/trade`: complete `RichTradeRecord`, persistence ports, and read-time participant mapping.
- Kafka port: complete `RichTradeEvent` transport contract.
- PostgreSQL port: `RichTradeModel`, repository and idempotent persister. Original matching trade numbers are informational; execution reference and Kafka position identify captures.
- App: listeners and one persisted accounting feed. No generated/mock transactions or external exchange adapters are mixed into this feed.

Maker/taker commissions on a RichTrade are assessed amounts. Fee transfers remain separate facts proving collection. Participant accounting rows are derived when read, not stored as duplicate execution records. Monetary columns use unconstrained PostgreSQL `NUMERIC`.

## Swap/OTC capture

`opex_swaps` preserves the complete Wallet swap payload: `swap:<reservationReference>` operation ID, reservation database ID and reference, quoted rate, quote and expiry times, actual source/destination amounts and assets, both transfer IDs and references, customer/recipient/system parties, all four wallet IDs/types, normal/admin transfer category, quote creator and execution admin, description, completion time and status. Kafka topic/partition/offset identify the source capture. Numeric values use unconstrained `NUMERIC`; timestamps are normalized to microseconds before persistence so identical replays compare consistently.

The unique operation ID and source position prevent duplicate captures. A changed payload under an existing identity is rejected. The operation and its two customer views share `operationId`; each view keeps its own `walletTransactionRef` and links the other via `relatedTransactionId`. Actual transfers remain separate `SWAP_SETTLEMENT` facts from `accounting_transactions`; the operation feed excludes those facts to avoid counting the same conversion twice. Raw feed includes them for reconciliation. Existing stored `SWAP_LEG` records remain readable and duplicate view identities are collapsed.

The current OTC implementation does not perform a separate fee transfer or provide an explicit fee breakdown. Capture preserves the quoted rate and actual amounts; it does not infer a fee or spread from rounding differences. Incomplete historical swap messages remain unresolved audit facts, excluded from operation totals. No backfill or external-system capture is added. Durable publication and broader delivery hardening remain separate work.

## Deposits and withdrawals

`opex_funding_operations` stores one full snapshot per lifecycle event, including operation UUID and database ID, user, status, currency, gross/principal amounts, assessed customer fee, transfer category, funding method, ON_CHAIN/OFF_CHAIN type, acting admin, gateway/network, known source/destination addresses, destination amount/asset, business/payment references, request/finalized wallet transaction IDs, parties and wallet IDs/types, notes, status reason, attachment reference, OTP requirement count, and creation/transition/completion times. Deposit accepted fees and source symbols are retained where provided. Kafka source position and capture time remain in the persisted model. Monetary fields are unconstrained `NUMERIC`; timestamps are normalized to microseconds before inserting and comparing replays.

Each snapshot is immutable. A later status does not overwrite the earlier actor, timestamps or payment references. Identical replays are accepted and conflicting payloads under the same lifecycle identity are rejected. `type + eventId` and Kafka source position identify captures; `operationId` connects status history and actual wallet movements.

These fields have distinct meanings:

| Field | Meaning |
| --- | --- |
| `transferCategory` | Accounting action such as DEPOSIT, DEPOSIT_MANUALLY, WITHDRAW_REQUEST, WITHDRAW_ACCEPT or WITHDRAW_MANUALLY. WITHDRAW_ACCEPT is the wallet settlement performed when the withdrawal is finalized. |
| `transferMethod` | Funding reason/channel such as CARD, SHEBA, IPG, BANK_DEPOSIT, MANUALLY, VOUCHER or REWARD. Reward-funded payment credits remain DEPOSIT. |
| `operationType` | ON_CHAIN or OFF_CHAIN. |
| `status` | Lifecycle state. Admin acceptance is ACCEPTED/pending; finalization is DONE/completed. |
| `applicator` | Acting admin for the captured transition, when one exists. The customer is retained separately in `userId`. |

Normal withdrawals capture REQUESTED, CREATED, ACCEPTED, DONE, CANCELED and REJECTED transitions as they occur. Manual admin withdrawals capture a direct DONE operation with their actual amount, wallet link and admin; they do not invent a prior hold transaction. Invalid deposits remain audit snapshots without a completed credit. Existing payout references are captured from internal records; no external system is queried.

Wallet transaction rows and generic accounting movement messages preserve `operationId`, `transferMethod` and `applicator`. Wallet migration `V19__funding_capture_metadata.sql` adds those fields and persists funding gateway IDs. Fee amounts in lifecycle snapshots describe the fee assessment; no separate fee settlement is invented where the source performs only a gross transfer.

The normal operation feed derives funding views from the latest captured state as of the requested period end: DONE deposits and ACCEPTED/DONE withdrawals. Canceled/rejected withdrawals and invalid deposits stay out of those totals. Deposit movement facts are excluded from operation totals to avoid counting the lifecycle credit twice. The raw feed retains the lifecycle and movement facts for reconciliation.

Lifecycle snapshots are read through `GET /internal/eventlog/accounting/deposits` and `/withdrawals` (see "Query endpoints" below); `operationId` returns the full history of one operation.

These endpoints retain detail for later accounting-report projections. Excel layouts, historical USDT valuation enrichment, historical backfill and durable publication are separate work.

## Full wallet-movement coverage

Every wallet transfer (`TransferManagerImpl.transfer`) now publishes one `accounting_transactions` event; no transfer category is skipped. The category mapping is an exhaustive `when`, so adding a `TransferCategory` without mapping it fails compilation.

| Type | Transfer categories | Operation feed |
| --- | --- | --- |
| TRADE, FEE, SWAP, REFERRAL, REWARD, DEPOSIT, WITHDRAW | as before | as before |
| WITHDRAW_HOLD | WITHDRAW_REQUEST, WITHDRAW_REJECT, WITHDRAW_CANCEL (main <-> cashout) | excluded (raw feed only) |
| ORDER_LOCK | ORDER_CREATE, ORDER_CANCEL, ORDER_FINALIZED (main <-> exchange) | excluded (raw feed only) |
| NO_CATEGORY | NO_CATEGORY, NORMAL (exact value kept in `transferCategory`) | excluded (raw feed only) |

Wallet-transfer events also carry `senderBalanceBefore/After` and `receiverBalanceBefore/After`. They are read back inside the transfer's DB transaction right after both balance updates; "before" is "after" minus the transfer's own net change on that wallet. Lifecycle snapshots and older rows leave them NULL.

Kafka keys: `accounting_transactions` is keyed by the perspective party (fallback `userId`); `deposit` and `withdraw_request` are keyed per operation (`deposit:<id>`, `withdraw:<id>`), so all states of one operation stay ordered on one partition. Identities used for deduplication remain in the payload.

## Query endpoints

`GET /internal/eventlog/accounting/movements` returns wallet movements from `opex_accounting_transactions`. Every parameter is optional; an omitted filter means "all".

| Parameter | Meaning |
| --- | --- |
| `from`, `to` | ISO date-time; `from` exclusive, `to` inclusive (same as the wallet deposit history), compared with `occurred_at` as stored (server local time). |
| `uuid` | Rows where the user is sender or receiver (or the recorded user). |
| `side` | `IN`, `OUT`, `INTERNAL`. With `uuid` it is relative to that user (OUT = sender, IN = receiver, INTERNAL = both); without it, the stored side. |
| `type` | `TRADE, FEE, SWAP, DEPOSIT, WITHDRAW, REFERRAL, REWARD, WITHDRAW_HOLD, ORDER_LOCK, NO_CATEGORY`. |
| `ownerLevel` | Wallet owner level of either party (`SYSTEM`, `NATURAL`, `LEGAL`, ...), case-insensitive. Logged from the wallet owner on every new movement; older rows have none. |
| `transferCategory`, `currency`, `walletType` | Exact wallet values. `currency` matches the source or destination currency; with `uuid`, `walletType` matches the user's own wallet. |
| `operationId`, `source` | Exact match. |
| `view` | `RAW` (default): every stored movement, paged. `OPERATION`: the de-duplicated operation feed, filtered in memory, bounded (no cursor; `truncated` tells when rows were cut). |
| `cursor`, `size` | Keyset paging over `(occurred_at, id)` ascending. `size` defaults to 500, max 5000. Pass `nextCursor` back until it is null. |

List parameters accept repeated values or comma-separated values. Invalid enum values or cursors return 400.

`GET /internal/eventlog/accounting/movements/summary` takes the same filters (RAW movements) and returns count and total amount per currency, type and side (and per period, see below). With `uuid`, IN rows use the destination currency/amount (what the user received).

Action endpoints read each action from its own table. All filters are optional, time ranges are `from` exclusive / `to` inclusive, results are sorted by time (`ascendingByTime`, default newest first) and paged with `limit` (default 500, max 5000) and `offset`.

| Endpoint | Source | Filters |
| --- | --- | --- |
| `GET /internal/eventlog/accounting/deposits` | `opex_funding_operations` (DEPOSIT lifecycle snapshots) | `from`, `to`, `uuid`, `status`, `currency`, `operationId`, `ownerLevel` |
| `GET /internal/eventlog/accounting/withdrawals` | `opex_funding_operations` (WITHDRAW lifecycle snapshots) | `from`, `to`, `uuid`, `status`, `currency`, `operationId`, `ownerLevel` |
| `GET /internal/eventlog/accounting/swaps` | `opex_swaps` | `from`, `to`, `uuid` (customer or recipient), `currency`, `ownerLevel` |
| `GET /internal/eventlog/accounting/trades` | `opex_rich_trades` | `from`, `to`, `uuid` (taker or maker), `symbol`, `ownerLevel` |

Referral payouts, rewards, fees, holds, order locks and uncategorized transfers are wallet movements: use `/movements?type=REFERRAL` (etc.).

The former `/accounting/transactions`, `/accounting/transactions/raw`, the POST write/publish endpoints and `/funding/*` were removed.

### Summaries

| Endpoint | Rows per | Values |
| --- | --- | --- |
| `/movements/summary` | currency, type, side | count, total amount |
| `/deposits/summary`, `/withdrawals/summary` | currency, status | operation count, total amount, total customer fee |
| `/swaps/summary` | source currency, destination currency | swap count, total source amount, total destination amount |
| `/trades/summary` | symbol | trade count, base volume, quote volume (matched quantity x matched price) |

Every row also carries owner levels: `/movements/summary` has `senderOwnerLevel` and `receiverOwnerLevel`; deposits, withdrawals and swaps have `ownerLevel` (the user / customer); trades have `ownerLevel` and `role` with one row per participant (each trade counts once for its taker and once for its maker, so sum only `role=TAKER` for market totals).

Each takes the same filters as its list endpoint, plus `interval` (`HOUR` or `DAY`) and `timezone` (default `Asia/Tehran`). With `interval`, every row also has `period`: the start of its hour/day in `timezone`, so a Tehran day is not split at UTC midnight. Jalali weeks, months and years are rolled up from `DAY` by the caller. Without `interval`, `period` is null (one bucket).

Stored times are `LocalDateTime` in the JVM zone of the service that wrote them. `app.accounting.stored-time-zone` (env `ACCOUNTING_STORED_TIME_ZONE`, default `UTC`) must name that zone for the buckets to be right.

Deposit and withdrawal summaries count lifecycle snapshots per status: filter `status=DONE` for completed operations.

### Owner levels

Wallet movements carry the wallet owner level of both parties (`system`, `NATURAL`, `LEGAL`). Each saved movement also updates `opex_owner_levels` with the latest known level per uuid (an older movement never overwrites a newer level). Deposits, withdrawals, swaps and trades join this table: their list and summary endpoints accept `ownerLevel` (repeatable, case-insensitive) and their summaries group by it. A uuid never seen in a movement since levels were captured is `UNKNOWN`. Levels are the latest known, not the level at the time of the action; levels rarely change.

### Access

All `/internal/eventlog/**` endpoints require a JWT with the `admin_accounting_report:read` permission (super-admin's `all` covers it), validated against Keycloak (`app.auth.cert-url`, `app.auth.iss-url`, env `KEYCLOAK_BASE_URL`, `TOKEN_ISSUER_URL`). `/actuator/**` stays open for health checks. A service calling these endpoints (e.g. the accounting report) must forward the caller's token.
