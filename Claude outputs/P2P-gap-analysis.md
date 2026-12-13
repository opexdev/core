# P2P re-enable: gap analysis

13 December 2026. Analysis only: no code was changed, merged or pushed.

> **Do not commit this file.** It describes unfixed weaknesses in a live exchange.

## Verdict

**Not ready to enable P2P, and the order branch is not ready to merge.**

1. `dev` already has money-safety gaps in order matching. The order branch does not close them.
2. The order branch stops the matching engine from starting, and removes the snapshots that let it restart safely.
3. The websocket branch is close. It needs one config fix and a few small safety fixes first.

Reviewed, all still the latest commits on 13 December:

| Repo | Branch | Commit | `dev` |
|---|---|---|---|
| core | `fix/order-acceptance-consistency` | `81c6e7e9` | `345df1c8` |
| premium | `refactor(websocket)-track-subscriptions-directly,-add-dedupe-and-job-safety` | `c90adad2` | `5b18c94b` |

**Evidence labels**
- **Proven**: reproduced with a test in a throwaway copy.
- **Code**: found by reading the code; not reproduced.

**Severity**
- **Blocker**: money loss or an outage. Fix before enabling P2P or merging.
- **High**: fix before real traffic.
- **Medium**: fix soon.

---

## 1. Money safety: already on `dev`

These matter most, and they exist whether or not you merge anything.

| # | Severity | Evidence | Gap | Fix |
|---|---|---|---|---|
| M1 | Blocker | Proven (settlement), Code (how it is reached) | **Orders can match before their funds are locked.** The engine and the accountant read `orders_*` independently. If a buyer's lock fails, the order may already have matched. The settlement query then pays the seller's coins to the buyer, while the buyer's payment stays stuck. Several orders sent at once can all pass the balance check, because it only reads the balance (`AccountantController.kt:26-36`, `FinancialActionRepository.kt:54-66`). | Lock funds first, then send the order to the engine. See decision D1. |
| M2 | Blocker | Proven | **A trade delivered twice is settled twice.** `handleTrade` never checks whether the trade was already processed (`TradeManagerImpl.kt:35`). Kafka can redeliver after any restart or timeout. | Record processed trades under a unique key, in the same database transaction as the settlement. |
| M3 | Blocker | Proven | **A trade that arrives before both its orders is queued twice** (`TradeManagerImpl.kt:42-48`), so it can also settle twice. | Queue it once. The unique key from M2 is the safety net. |
| M4 | Blocker | Proven | **A cancel that overtakes a trade refunds too much.** It refunds the whole remaining amount without checking the engine's remaining quantity (`OrderManagerImpl.kt:180-201`). | Compare with the quantity in the cancel event. Hold the cancel until the missing trades are applied. |
| M5 | High | Code | **Order of messages is not guaranteed.** The gateway sends orders without a key to a topic with 10 partitions (`OrderRequestEventSubmitter.kt:20`). A cancel can overtake its order, and time priority is not reliable. | Use the pair as the message key. |
| M6 | High | Code | Two events for one order can overwrite each other: the order row is loaded, changed and saved without a lock. | Lock the row while processing it. |
| M7 | High | Proven (engine) | **The engine lets any user cancel any order** if they know its ID (`SimpleOrderBook.kt:175`, where the check is only a comment). The `api` module checks the owner, but the gateway does not, and order IDs are broadcast in the public order book. | Check the owner in the engine. |
| M8 | Medium | Code | Settlement records are archived after 30 days. A trade on an older order then fails, because its parent record is missing (`FinancialActionLoaderImpl.kt:57`). | Handle archived parents, or don't archive while the order is open. |
| M9 | High | Code | All accountant endpoints, and wallet `/v2/transfer/**`, `/deposit/**` and `/inquiry/**`, need no login (accountant `SecurityConfig.kt:15`, wallet `SecurityConfig.kt:80-85`). | Confirm they can't be reached from outside. Longer term, require service authentication. |

---

## 2. Order branch (`fix/order-acceptance-consistency`)

The idea is sound: calculate on a copy of the book, publish everything in one Kafka transaction, then make the copy live. The implementation is incomplete.

| # | Severity | Evidence | Gap | Fix |
|---|---|---|---|---|
| O1 | Blocker | Proven | **The engine does not start.** `OrderBookTransitionSubmitter.kt:16` needs a `KafkaTemplate<String, Any>` that nothing creates. | Add a dedicated transactional template for it. |
| O2 | Blocker | Proven | **Order book snapshots are no longer saved.** Nothing sends `OrderBookPublishedEvent` any more. After a restart the engine loads an old book, so filled or cancelled orders can come back. Live depth on the website also stops. | Send the event after each successful commit. |
| O3 | Blocker | Proven | **Resting orders are lost on upgrade.** Snapshots saved by today's version have no order counter, so it restarts at 0 and new orders replace existing ones (`SimpleOrderBook.kt:429`). | Start from the highest existing order ID. |
| O4 | Blocker | Proven (shared ID), Code (effect) | **The two engines would block each other.** `matching-engine` and `matching-engine-duo` share the transaction ID `matching-engine-tx` (`EventsKafkaConfig.kt:35`) on the same Kafka. | Give each engine its own stable ID. |
| O5 | Blocker | Code | **There is no way out of the RECOVERING state.** After about 100 seconds of retries, every order goes to the dead-letter topic. Its funds can stay locked. | Reload the book and resume automatically. Don't dead-letter orders for temporary failures. |
| O6 | Blocker | Code | A command can run twice if the failure happens after the commit, or the commit result is unclear. | Store the last processed offset in the book and skip older ones. |
| O7 | High | Code | No consumer ignores rolled-back messages. The accountant could settle trades the engine rolled back. | Set `read_committed` on the consumers. |
| O8 | High | Code | `orderbook_changelog` is written but never read, and its topic isn't configured. | Configure it as a compacted topic and use it for recovery. |
| O9 | High | Code | The full book is sent for every command. The 2 MB limit in `application.yml:13` isn't applied to these producers, so Kafka's 1 MB default is used. A large book would stop its pair. | Apply a larger limit and compression. |
| O10 | Blocker | Code | **Viewing a wallet can redirect bank deposits.** `WalletOwnerController.kt:53-54` overwrites the wallet owner's bank-deposit ID with the *caller's* ID, or clears it. `DepositService.kt:147` uses that ID to decide who receives a deposit. | Update it only when the caller owns the wallet and the ID isn't empty. |
| O11 | Medium | Code | The same endpoint now returns an empty response instead of "not found". It also has an unused Kafka import (line 13). | Restore the error and remove the import. |
| O12 | Medium | Code | After the merge, the trade clean-up block appears twice in the market `schema.sql` (lines 81 and 101). | Keep one. |

Tests: the existing 22 `matching-engine-core` tests pass on the merged code, but none of them starts the application, so they miss O1 and O2.

---

## 3. Websocket branch

Worth merging after W1 to W4. It correctly counts anonymous viewers, removes duplicate trades and makes the scheduled jobs thread-safe.

| # | Severity | Evidence | Gap | Fix |
|---|---|---|---|---|
| W1 | Blocker | Code | **The Redis setting changed format.** `dev` uses `url: ${REDIS_HOST}`, which only accepts `redis://...`. The branch uses it as a plain host name. Your current value is therefore almost certainly a URL, and it would break. | Change the deployed value in the same release, or keep `url`. |
| W2 | Blocker | Proven, already on `dev` | **Anyone can broadcast fake prices.** A client that wasn't logged in sent "FAKE PRICE" to a public topic, and another viewer received it (`WebSocketAuthorizationConfig.kt`: `anyMessage().permitAll()`). | Block clients from sending to `/topic/**` and `/queue/**`. |
| W3 | High | Code | Each connection can buffer 8 MB while the service has 256 MB of memory. A few dozen slow clients could crash it (`WebSocketConfig.kt`). | Make it configurable, start at about 2 MB, and raise the memory. |
| W4 | High | Code | Anonymous clients can ask for any symbol and any depth, and each combination creates work on the server. | Allow only listed symbols and a few depth values. |
| W5 | Medium | Code | If one viewer leaves just as another joins, the new one can be missed and stop receiving updates (`SubscriptionTracker.kt:37` and `73`). | Add and remove in one atomic step. |
| W6 | Medium | Code, already on `dev` | Order updates are handled in parallel, so a user's order status can go backwards. | Process updates in order for each order. |
| W7 | Medium | Code | The websocket module has no tests. | Add tests for W2, W4 and W5. |

---

## 4. Recovery

| Failure | Today | Missing |
|---|---|---|
| Engine restarts | Loads the Redis snapshot (`dev`). Broken on the branch (O2, O3). | Compare Redis with the changelog and load the newest. Refuse to start if neither can be read. |
| A settlement step fails | Retried, then marked `ERROR`. Every later step for that order waits forever. | An alert, and an admin action to retry it. Retrying is safe because the wallet ignores a repeated transfer reference. |
| A message can't be processed | Saved in `dead_letter_events`. | An alert, and a reviewed replay tool. **Only safe after M2 and O6.** |
| Orders, locked funds and the book disagree | Nobody is told. | The daily checks in section 5. |
| A bad release | No written plan. | A runbook: stop the pair, let queues empty, run the checks, roll back. Test whether the old version can read new snapshots. |

---

## 5. Tracing wallet changes

**Today:** `transaction` and `user_transaction` record transfers, but nothing proves that balances match them. Wallets are created with an opening balance that has no transaction (`WalletManagerImplV2.kt:193` and `241`), and a direct database change leaves no trace. Your accounting report explains what happened by type; it doesn't prove balances are correct.

**Recommended:**

1. **A ledger table, `wallet_ledger`**, filled by a database trigger on every balance change: before, after, difference, transaction, time and database user. It can't be edited or deleted, and it also catches manual changes. It starts with one opening row per wallet.
2. **Four automatic checks:**
   - Each wallet balance equals its latest ledger row.
   - Every ledger change has a matching transaction.
   - For each currency, the total changes only through deposits, withdrawals and other approved sources.
   - Each user's `EXCHANGE` wallet equals the amount locked in their open orders. This one would catch M1 to M4.
3. **An alert** when any check fails, and an automatic stop of the affected pair.

**Migration clash:** `dev` has wallet migration `V18__add_withdraw_impersonated`, while your accounting branch has a different V18 and a V19. Flyway refuses to start with two V18 files. Renumber the accounting ones to V19 and V20, then use V21 for the ledger. If the accounting ones already ran on a shared database, its Flyway history needs fixing too.

---

## 6. Suggested branches and order

Start every branch from `dev`. Both reviewed branches merge into it without conflicts; `main` conflicts in many unrelated files.

| Step | Repo | Suggested branch | Contains | Done when |
|---|---|---|---|---|
| 1 | premium | `fix/websocket-hardening` | Websocket branch + W1 to W5, W7 | The fake-price test is blocked and Redis connects on staging |
| 2 | core | `feature/wallet-ledger` | Section 5 | All checks are clean on a copy of production data |
| 3 | core | `fix/settlement-idempotency` | M2 to M6, M8, O7 | Replayed and reordered messages never change the totals |
| 4 | core | `fix/engine-transactional-recovery` | Order branch + O1 to O6, O8 to O12, M7 | Killing the engine mid-trade loses and repeats nothing |
| 5 | core | `feature/lock-funds-before-match` | M1 | Many orders at once can't spend the same balance |
| 6 | core | `feature/p2p-recovery-tools` | Section 4 | Each failure has been rehearsed on staging |

Steps 1 and 2 are independent and can start now. Step 2 comes early so the checks can verify every later step. W2 affects your live website whatever happens with P2P, so it's worth releasing first.

### Before enabling P2P

- [ ] All blockers are fixed, and steps 1 to 6 have run on staging
- [ ] Load test done while restarting the engine, the accountant and Kafka
- [ ] All wallet checks are clean for several days
- [ ] Only one engine runs for each pair
- [ ] Internal endpoints (M9) and the Java debug port 5005 set in `docker-compose.yml` can't be reached from outside
- [ ] Start with **one low-volume pair** and small limits, then add others gradually

---

## 7. Decisions for you

**D1. How should funds be locked before matching?**

| Option | Good | Bad |
|---|---|---|
| **A. The accountant locks, then forwards the order to the engine** (recommended) | The engine only sees funded orders. Works with Kafka retries. | Changes the order flow; orders take slightly longer |
| B. The gateway locks directly in the wallet | Simple; the user sees the error at once | Needs a release step for when sending the order fails |
| C. Settle a trade only once both locks have succeeded | Smallest change | Stops the theft, but unfunded orders still match, leaving stuck trades |

C can serve as a short-term safety net, but not as the final fix.

**D2. Has the accounting migration V18 or V19 already run on a shared database?** This decides how to renumber them.

---

## Not checked

- The real deployment: Kubernetes files, the live `REDIS_HOST`, and whether ports are exposed.
- End-to-end behaviour on real Kafka, or under load.
- Accountant and wallet test suites in full. Only `TradeManagerImplTest` ran: its 4 existing tests pass.
- The frontend and the `mm-bot` project.
