# Wallet API

A small wallet service built with Spring Boot 4.2, Java 25, Maven, JPA and H2. Accounts hold a balance in **paise**. Money can be deposited and transferred between accounts, a transfer can never take a balance below zero, and requests can be retried safely with an idempotency key.

## Run

Requires **JDK 25** (set `JAVA_HOME`). Maven is not needed; the wrapper downloads it.

```
./mvnw spring-boot:run        # macOS / Linux
.\mvnw.cmd spring-boot:run    # Windows
```

The service listens on `http://localhost:8080`. Data is stored in `./data/wallet.mv.db` and survives restarts; delete the `data/` folder to reset it. H2 file mode allows one process at a time, so stop the app before running anything else that opens the file.

## Test

```
./mvnw test                   # macOS / Linux
.\mvnw.cmd test               # Windows
```

Tests use their own in-memory database, so they never touch `data/` and can run while the app is running.

| Test | Checks |
|---|---|
| `transferMovesMoneyBetweenAccounts` | A valid transfer moves exactly the amount |
| `transferBeyondBalanceIsRefusedAndChangesNothing` | `422`, balances and transaction count unchanged |
| `transferOfExactBalanceIsAllowedAndLeavesZero` | Boundary case |
| `sameIdempotencyKeyAppliesTransferOnce` / `...DepositOnce` | A replay is applied once |
| `reusingKeyWithDifferentRequestIsRejected` | `409` |
| `invalidAmountsAndAccountsAreRejected` | `400` and `404` cases |
| `concurrentTransfersNeitherCreateNorDestroyMoney` | 400 parallel transfers: total unchanged, no negative balance |

## API

JSON in and out; amounts are integer paise.

| Operation | Request | Body | Success |
|---|---|---|---|
| Create account | `POST /accounts` | none | `201` `{accId, balancePaise}` |
| Read balance | `GET /accounts/{accId}` | none | `200` `{accId, balancePaise}` |
| Deposit | `POST /accounts/{accId}/deposits` | `{amountPaise}` | `200` transaction |
| Transfer | `POST /transfers` | `{fromAccountId, toAccountId, amountPaise}` | `200` transaction |

Deposit and transfer accept an optional `Idempotency-Key` header. A transaction looks like:

```json
{ "txnId": 3, "type": "TRANSFER", "fromAccountId": 1, "toAccountId": 2, "amountPaise": 4000, "createdAt": "2026-12-02T17:23:13Z" }
```

| Error | When |
|---|---|
| `400` | Amount is 0 or negative, transfer to the same account, missing account id, malformed JSON |
| `404` | Account does not exist |
| `409` | Idempotency key already used for a different request |
| `422` | Insufficient balance |

Example (macOS / Linux; on Windows PowerShell use `curl.exe` and escape the JSON quotes):

```
curl -X POST localhost:8080/accounts
curl -X POST localhost:8080/accounts/1/deposits -H "Content-Type: application/json" -d '{"amountPaise": 10000}'
curl -X POST localhost:8080/transfers -H "Content-Type: application/json" -H "Idempotency-Key: demo-1" \
  -d '{"fromAccountId": 1, "toAccountId": 2, "amountPaise": 4000}'
curl localhost:8080/accounts/1
```

### Postman

The Postman collection is in this repository at `postman-collections/wallet-api.postman_collection.json`. Import it into Postman and run it with the Collection Runner (service must be running). It creates two fresh accounts per run and asserts every response, including a deposit, a transfer, a replay, and the `400`, `404`, `409` and `422` cases.

## How it works

```
Controller  ->  WalletService (@Transactional)  ->  Repositories  ->  H2
```

- `controller/WalletController` maps HTTP to the service and back. It holds no logic.
- `services/WalletService` holds every rule.
- `entities/` has `Account` and `Transaction`; `enums/TransactionType` is `DEPOSIT` or `TRANSFER`; `dto/` has the request and response records.

A transfer, in one database transaction:

1. Reject amounts of 0 or less and transfers to the same account (`400`).
2. Lock both account rows with one `SELECT ... FOR UPDATE ... ORDER BY id` (`404` if missing).
3. If the `Idempotency-Key` was used before, return the original transaction (or `409` if the request differs).
4. If the balance is too low, throw `422`. Nothing has changed yet, so nothing is saved.
5. Move the money and save a `Transaction` row.

Why it is safe:

- **No negative balance:** the balance is checked only after the row locks are held, so concurrent transfers cannot both spend the same money.
- **No deadlocks:** both rows are locked in id order in one query.
- **Idempotency:** the key is a unique column on the `transactions` row, so the key and the money movement commit together. The key is checked after the locks, so simultaneous duplicates are serialised, and before the balance check, so a replay returns the original result even if the balance has since changed. Refused requests are not stored, so a retry is evaluated again.
- **No rounding errors:** balances are `long` paise.

## Limitations and what I would change

**One thing I would change:** replace `ResponseStatusException` with typed exceptions and a `@RestControllerAdvice`, so errors carry a stable machine-readable code (for example `INSUFFICIENT_BALANCE`) instead of relying on Spring's default error body.

Other limitations:

- Idempotency keys never expire. Redis with a TTL would add expiry but needs a second store that can disagree with the database after a crash, so I kept the key in the same transaction as the money.
- Using one key concurrently on two different accounts is rolled back safely by the unique constraint, but returns `500` instead of `409`.
- No authentication, no transaction history endpoint, single database node.
