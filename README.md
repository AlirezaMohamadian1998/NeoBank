# NeoBank

NeoBank is a work-in-progress banking backend built as a personal portfolio project with Java and Spring Boot. The project focuses on reliable money movement, ledger integrity, transaction safety, and clean domain boundaries rather than production banking integrations.

The companion React + TypeScript frontend lives in [NeoBank-Web](https://github.com/AlirezaMohamadian1998/NeoBank-Web).

## Current features

- Email-first signup: a customer first proves they own the address through a single-use link, and only then chooses a name and password. The answer never reveals whether an email is already a customer
- Forgotten passwords reset through a single-use, short-lived email link, and an email to the customer whenever the password changes
- Cookie session login for the web app and bearer token login for API clients, with CSRF protection, a temporary lock after repeated failed logins, per-IP rate limits on login, signup, and password resets, and a per-address cooldown on signup and reset emails
- Account security self-service: a list of the customer's active sessions, ending one of them or all others, at most five sessions per customer, and password changes that end the other sessions and every earlier bearer token
- Current and savings accounts in TRY, USD, EUR, and GBP
- Savings accounts that earn tiered interest on each day's balance above a minimum, paid monthly by a daily scheduled job, with the accrued interest and its breakdown on the account and the bank's rates per currency
- Freezing, unfreezing, and closing current and savings accounts. Closing pays the interest earned so far and the whole balance out to another of the customer's accounts
- Deposits, withdrawals, and account-to-account transfers, including cross-currency operations
- Short-lived, customer-scoped, single-use FX rate locks for cross-currency money movement
- Debit and credit card issuance, retrieval, and lifecycle management (activate, freeze, block, close)
- Card payments in two steps, through one endpoint for both card types: an authorization holds the money, then a merchant account inside NeoBank captures all or part of it or releases it. Payments to external merchants, through settlement accounts, are captured at once. Holds that are never captured expire after 7 days
- Available balance and available credit that leave out money on hold
- Credit cards backed by a credit account with a credit limit, repayments from current accounts (cross-currency with an FX rate lock), credit balances after refunds, and payouts of a credit balance to a current account
- Closing a credit account with a payoff quote: the balance plus interest up to the day, valid until midnight, paid off and closed in one step
- Monthly credit card statements with a minimum payment, interest on the average daily balance with a grace period, and a late fee when the minimum payment is missed, run by a daily scheduled job
- Installment loans: instant approval by rules, payout to a current account, a fixed repayment schedule of equal monthly installments, daily automatic collection, a pay button for due, overdue, and the next installment, late fees and penalty interest on late installments, and early payoff with a quote
- Full refunds of card purchases by the merchant account's owner, at current FX rates for cross-currency purchases
- Per-transaction and daily card spending limits, with bank defaults and maximums per currency that customers can adjust
- Paginated and filterable transaction history for current accounts, credit cards, and single cards, plus the lines of each credit card statement and the repayment schedule of each loan
- A detail view of every transaction from the viewer's side: the counterparty of a transfer, the card behind a purchase, the installment behind a loan repayment, the breakdown of a loan payoff, and the statement behind a credit card charge, and the period and per-tier breakdown of a savings interest payment
- Double-entry ledger postings with internal settlement accounts, where every currency balances on its own: cross-currency movements go through a per-currency FX clearing account
- Internal accounts that take postings without a shared balance row, so parallel deposits, withdrawals, and card payments in one currency don't conflict: their balances are projected from the entries through Kafka
- A transactional outbox that publishes domain events to Kafka, idempotent consumers with retries and dead-letter topics, and a nightly reconciliation of every balance and transaction
- Emails for a transfer received from another customer and for a failed loan collection, sent through the outbox like the signup and password emails
- Idempotent money-movement and card requests
- Optimistic concurrency control with automatic retries and transactional rollback guarantees, plus pessimistic locks so a purchase can be refunded only once and an authorization captured, released, or expired only once
- Database versioning with Flyway
- Open Exchange Rates integration behind a provider abstraction, with cached and normalized rates
- An OpenAPI description of every endpoint, with Swagger UI: each request and response field, every error the endpoint can return, and both ways to sign in
- An Audit Log, kept forever, of sign-ins and failed sign-ins, password changes and resets, ended sessions, and changes to accounts, cards and loans, with the IP address and user agent. Customers read their own events
- An admin area for Admins, who are set in configuration and sign in separately from customers: read-only views of every customer's profile, accounts, cards, statements, loans and transactions, every transaction in the bank with all its postings, the bank's own accounts, a money summary per currency, and a search over the whole Audit Log. Every view and search an Admin makes is itself recorded

## Architecture

NeoBank is a Spring Boot monolith organized by feature.

- Operation-specific services coordinate deposits, withdrawals, transfers, card payments, captures and releases, card refunds, credit card repayments and payouts, and credit account closings.
- `LedgerPostingService` is the central boundary for balance changes and ledger-entry creation.
- A `BankTransaction` groups its ledger entries and can complete only when debits equal credits in every currency.
- Internal settlement accounts provide the bank side of deposits, withdrawals, and external card purchases.
- Internal accounts (settlement, FX clearing, income, and expense) are append-only inside a posting (see [ADR 0012](docs/adr/0012-append-only-internal-accounts.md)). `LedgerPostingService.postInternal` writes the entry with no balance after it, doesn't touch the account row, and records an `InternalEntryPosted` event in the outbox in the same transaction. A Kafka consumer applies each entry once to the account's projected balance, which can lag behind the entries for a moment. Customer accounts keep their balance and bounds checked inside the posting.
- A cross-currency transaction posts four entries. The customer side is posted as before, one entry in each currency, and `LedgerPostingService.postFxClearing` then offsets each currency against the internal FX clearing account in that currency. A EUR to USD transfer of 100 EUR at 1.08 debits the source 100 EUR and credits the FX clearing account 100 EUR, then debits the FX clearing account 108 USD and credits the target 108 USD.
- FX clearing accounts are `LIABILITY` ledger accounts with no minimum, so a clearing balance shows the bank's open position in that currency: positive when the bank took in more of it than it paid out, negative when it paid out more. Customer views and statements never show clearing entries.
- Idempotency records store a hash of a canonical request and a reference to the original result, so retries replay instead of repeating. A scheduled job runs every day at 02:00 UTC and deletes records older than the configured retention (24h by default, `idempotency.retention`, `idempotency.cleanup-cron`), and also runs at startup to catch up.
- Ledger accounts use `@Version`, and conflicting writes are retried with Spring's `@Retryable`.
- Cross-currency transactions store an FX snapshot of the rates used.
- A refund is a new transaction with its own ledger entries; the original purchase keeps its entries and only moves from `COMPLETED` to `REFUNDED`.
- Debit and credit cards share a `Card` base class. Purchases and refunds work on any card through its linked ledger account: a debit card's funding account, or a credit card's credit account.
- Every ledger account has an optional minimum and maximum balance. The minimum is enforced on every posting and by a database check; a current account and a loan have a minimum of 0. Internal accounts have no bounds, because their balance is projected after the posting and nothing could check one in time. The maximum is a spending limit: only customer spending is checked against it, so bank charges such as interest and late fees can go over it.
- A credit account owns an `ASSET` ledger account: the bank is owed what the customer spends. Its ledger account has no minimum, which is how a credit balance (a negative balance) is stored, and the credit limit is its maximum.
- One spending check on the ledger account covers every card: how much it can still spend is the balance above the minimum for a current account, and the room below the maximum for a credit account. Going past it is `Insufficient funds` or `Credit limit exceeded`.
- A hold is a reserved amount on the ledger account (`held_amount`), not a posting. What a ledger account can still spend leaves holds out, a debit can't use held money, and a ledger account with holds can't be closed. Money coming in, such as a credit card repayment, ignores holds.
- A current or savings account has no status column: its status (`ACTIVE`, `FROZEN`, or `CLOSED`) is its ledger account's. A frozen ledger account rejects debits and new holds but still takes credits. Capturing a hold placed before the freeze still goes through, because the capture debits the money the hold reserved and releases that hold in one step.
- A card authorization is its own row with a status: `AUTHORIZED`, `CAPTURED`, `RELEASED`, or `EXPIRED`. Authorizing places the hold. Capturing releases the whole hold and posts a `CARD_PURCHASE` transaction for the captured amount, so the rest becomes free in the same transaction. The captured amount is read from that purchase, and the held amount is worked out from the authorized amount and the FX rates stored at authorization, which the purchase reuses.
- A scheduled job expires authorizations whose hold period has passed, each in its own transaction under a pessimistic lock, the same lock that capture and release take.
- Card spending limits live on the card, while daily usage is a separate running total per card and day. That total uses `@Version` and the same retries as ledger accounts, so concurrent purchases can't exceed the daily limit.
- FX provider responses are validated, cached with Caffeine, and normalized to the requested base currency. If the provider publishes its hourly rates late, rates up to two hours old are still served, and the provider is asked again at most once a minute.
- A daily scheduled job closes credit card statements and charges late fees. Each credit account is handled in its own transaction under a pessimistic row lock, and a unique constraint on the account and statement date backs it up, so several application instances can run the job at once without creating a statement twice. An account that hits a version conflict is retried on its own, and one that still fails is logged and picked up by the next run.
- Interest is a `CREDIT_CARD_INTEREST` transaction that debits the credit account and credits an internal interest income account, a new `INCOME` ledger type.
- A used FX rate lock is recorded with the transaction's FX snapshot, and a unique constraint on the lock ID lets each lock price only one transaction, even when two requests use it at once.
- A late fee is a `CREDIT_CARD_LATE_FEE` transaction that debits the credit account and credits an internal fee income account, also `INCOME`. It is linked to the statement it was charged for, and a statement can hold only one link, so running the job again never charges twice.
- A credit account is closed when its ledger account is closed; there is no separate status. A closed ledger account rejects every posting.
- A close takes a pessimistic lock on the credit account as the first query of its transaction, so two closes of the same card run one after the other and the second sees the first one's result.
- Closing a current or savings account locks it and its payout account in id order, so two closings paying out to each other can't deadlock, and the payout account can't close in between.
- Applying for a loan and changing a loan's repayment account read the account with a shared lock, and closing looks for loans repaying from the account with a locking read, so a loan can't start repaying from an account that is closing at the same moment.
- FX rate locks and payoff quotes are kept in Redis as JSON, so every application instance sees them and they survive an application restart. Locks are keyed by customer and lock ID and expire after the lock duration. Quotes are keyed by customer, card (or loan), and quote ID, and each expires at its own `expiresAt`; a quote that has already expired is not stored.
- Audit timestamps come from the application's `Clock` bean, so tests can move time.
- Every transaction list is a page of ledger entries mapped to the same row types, so a purchase, refund, or repayment looks the same whichever list it appears in. Card details and authorization times for purchase and refund rows, and the loan and installment for loan rows, are loaded with one query per page for each.
- A loan owns an `ASSET` ledger account that holds the outstanding principal. The payout is a `LOAN_DISBURSEMENT` transaction that debits it and credits the customer's account.
- A loan's repayment schedule is fixed when it is paid out and stored as one row per installment (see [ADR 0001](docs/adr/0001-fixed-loan-repayment-schedule.md)). An installment's status is derived from its due date and whether it was paid, and a loan is paid off when its ledger account is closed; neither has a status column. Late fees and penalty interest aren't stored either: what's owed is worked out from the date, and what was paid is the linked transaction.
- Collecting an installment moves its charges onto the loan first, each a transaction that debits the loan and credits an income account: `LOAN_INTEREST` and `LOAN_PENALTY_INTEREST` to interest income, `LOAN_LATE_FEE` to fee income. Then one `LOAN_REPAYMENT` takes the installment plus its late fee and penalty interest from the repayment account. The customer sees one line per installment, and interest and fees become income only when they are collected.
- A payoff works the same way with one `LOAN_PAYOFF` transaction for the whole quoted amount, so the customer sees one line. The charges of the installments it settles are linked to those installments, which is how the installment list can still show what each one was charged.
- Savings interest rates live in a table of rate schedules, one per currency and effective date, each with its minimum balance and its tiers. A rate change is a new schedule added by an insert-only Flyway migration; schedules are never edited, deleted, or back-dated.
- Each interest period is a row with its breakdown lines, which keep the schedule and tier they were earned at, so a paid period never changes when rates do. The amount is the sum of the lines; it isn't stored.
- Interest is a `SAVINGS_INTEREST` transaction that debits an internal interest expense account, a new `EXPENSE` ledger type, and credits the savings account. A period that earned 0.00 has a row but no transaction.
- A daily scheduled job pays savings interest. It only picks savings accounts whose last period ended a month ago or earlier, and those never paid. Each account is handled in its own transaction under a pessimistic lock on the account row, and a unique constraint on the account and period start backs it up, so running the job twice never pays twice.
- A daily scheduled job collects due installments. Each loan is handled in its own transaction under a pessimistic lock on the loan row, which the pay button and the payoff take too, so they can't collect the same installment twice. Applying locks the customer row, so parallel applications can't go over the maximum number of active loans.
- With several application instances, each scheduled run of a job takes a lock in Redis (ShedLock), so only one instance runs it; the others skip that run. A lock is held for at least a minute, so instances whose clocks differ slightly don't run a fast job twice, and for at most 30 minutes, so a crashed run's lock expires. The startup catch-up run takes no lock and runs on every instance, so a lock left by a crashed run never stops a restarted instance from catching up. The row locks and unique constraints above keep that duplicate work from posting anything twice.
- Events go into an `outbox_events` table in the same transaction as the change they describe, so an event exists exactly when its change committed. A publisher polls the table every 500 ms under a ShedLock lock, so one instance publishes at a time, in insert order: it takes up to 100 unpublished rows (`outbox.publish-batch-size`), sends each to Kafka keyed by its aggregate id, waits for the broker's acknowledgement, and marks them published. A crash after sending and before marking sends them again, so every consumer expects duplicates. A daily job at 02:15 UTC deletes published rows older than 7 days (`outbox.retention`, `outbox.cleanup-cron`).
- There is one topic per aggregate type: `neobank.internal-account` (3 partitions, keyed by the internal account's ledger reference), `neobank.transfer`, `neobank.loan`, and `neobank.customer` (1 partition each). Topics keep events for 7 days. Customer events are keyed by a SHA-256 hash of the email, so one address's events stay in order without the address appearing in Kafka keys.
- Events are versioned JSON, with `event-id`, `event-type`, and `event-version` headers, and carry everything their consumer needs, such as the recipient's email. A fixture per event version pins its JSON: adding a field keeps the version, while renaming or removing one needs a new version that consumers accept alongside the old one.
- Each consumer records the event ids it has handled in its own table, in the same transaction as its work, and skips an id it has seen. The projection keeps its rows for good; the notification consumer keeps them for 7 days, deleted by a daily job at 02:45 UTC. A failing event is retried after 1, 2, and 4 seconds, then moved to the topic's `-dlt` dead-letter topic, which keeps it for 14 days.
- The notification consumer sends every customer email. A signup or password-reset request only records its event; the consumer then checks whether the email is a customer, applies the mail cooldown, creates the link token, and sends the email. The email is sent before the handled event commits, so a crash between the two sends it twice rather than never.
- A nightly job at 03:30 UTC (`reconciliation.cron`) checks every ledger account's stored balance against the sum of its applied entries, and that every transaction's debits equal its credits in each currency. Mismatches are logged at `ERROR`. It checks everything each night rather than only what changed since the last run: at this project's size a full check is cheap, and it can't miss anything when the job skips a night.
- At this project's traffic, a pessimistic lock on each internal account row would also have stopped the conflicts. Kafka and the outbox are here mainly to show the pattern; ADR 0012 has the trade-off. The publisher polls the table; Debezium reading PostgreSQL's write-ahead log is the upgrade path, and the outbox columns already follow its Outbox Event Router names.
- Each customer's password version is a column on the customer row. A password change or reset raises it with one atomic `UPDATE`, in the same transaction as the new password. It isn't mapped on the entity, so saving a customer can never write an old version back.

## Technology stack

- Java 21 and Spring Boot 4
- Spring MVC, Spring Security, OAuth2 Resource Server, and JWT
- Spring Session and Redis
- Apache Kafka (single KRaft node) and Spring for Apache Kafka
- Spring Mail, with Mailpit as the local mail server
- Spring Data JPA and Hibernate
- PostgreSQL and Flyway
- Spring `RestClient` and Open Exchange Rates
- Caffeine cache
- ShedLock
- springdoc-openapi and Swagger UI
- Maven and Docker Compose
- JUnit 5, AssertJ, Mockito, MockMvc, Testcontainers, and Awaitility

## Running locally

Requirements:

- Java 21
- Docker
- An [Open Exchange Rates](https://openexchangerates.org/) app ID

Set the required environment variables:

```text
JWT_SECRET=<Base64-encoded secret of at least 32 bytes>
OPEN_EXCHANGE_RATES_APP_ID=<your app id>
```

Start PostgreSQL, Redis, Kafka, and Mailpit:

```bash
docker compose up -d
```

Redis keeps the login sessions, the failed-login counters, the per-IP rate-limit counters, the signup and password-reset links and the mail cooldowns, FX rate locks, payoff quotes, and the scheduled job locks, with append-only persistence so they survive a Redis restart. Sessions are indexed by customer so they can be listed and ended; for that, Spring Session turns on Redis keyspace notifications at startup. A managed Redis that refuses the `CONFIG` command needs `notify-keyspace-events` set to `Egx` on the server and `spring.session.data.redis.configure-action: none` in the app. The local profile connects to `localhost:6379` with the compose password `redis-local`. Other environments set `REDIS_HOST`, `REDIS_PORT` (default 6379), and `REDIS_PASSWORD`; set `REDIS_PASSWORD` before `docker compose up` to change the compose password.

Kafka runs as a single KRaft node without replication; the app creates its topics at startup. The local profile connects to `localhost:9092`; other environments set `KAFKA_BOOTSTRAP_SERVERS`, and the app doesn't start without it.

Mailpit catches every email the app sends; read them at http://localhost:8025. The local profile sends to `localhost:1025` and builds links to a web app at `http://localhost:5173`. Other environments set `MAIL_HOST`, `MAIL_PORT` (default 587), `MAIL_FROM` (default `no-reply@neobank.example`), and `FRONTEND_BASE_URL`, the web app address that email links open.

Run the application with the local profile:

```bash
bash mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

On Windows, use `mvnw.cmd` instead of `bash mvnw`.

### Admins

Admins come only from configuration, as an email and a BCrypt password hash each:

```yaml
admin:
  admins:
    - email: admin@neobank.example
      password-hash: "{bcrypt}$2y$10$..."
```

or as environment variables, `ADMIN_ADMINS_0_EMAIL` and `ADMIN_ADMINS_0_PASSWORD_HASH`, then `_1_` for a second Admin. One way to make a hash is `docker run --rm httpd:2.4-alpine htpasswd -nbB -C 10 "" '<password>' | tr -d ':\n'`, with `{bcrypt}` put in front. The app refuses to start with a malformed hash or the same email twice.

- **Adding an Admin:** add the entry and redeploy. At startup the app creates the Admin's row in `admins` (email and creation time only; the hash stays in configuration) so their Audit Events can point to it.
- **Changing an Admin's password:** put the new hash in configuration and redeploy. That ends the Admin's earlier sessions and bearer tokens; a redeploy without a new hash keeps them signed in.
- **Removing an Admin:** delete the entry and redeploy. They can no longer sign in, and their row stays for the Audit Log.

There is no Admin signup, password change or password reset through the API.

### Upgrading a deployment from before the outbox

Password versions moved from Redis to PostgreSQL, and every customer's version starts at 0. A session or bearer token issued before a password change that Redis had counted would carry version 0 again and work. So the first deploy of this version ends every session and token once, by hand:

1. Set `KAFKA_BOOTSTRAP_SERVERS`.
2. Delete the Spring Session keys in Redis.
3. Rotate `JWT_SECRET`.

Everyone signs in again once. Since this is a portfolio project, the cutover is a manual step; a real bank would enforce it in code, for example by starting every version above any number Redis ever gave out, or by rejecting tokens issued before the deploy.

### API docs

With the app running, the OpenAPI description is at http://localhost:8080/v3/api-docs and Swagger UI at http://localhost:8080/swagger-ui.html. Both are public in every profile; the spec shows nothing the code doesn't.

Endpoints are grouped by area, and each lists its errors as Problem Details. To try the protected ones in Swagger UI:

- **Bearer token:** call `POST /api/auth/token`, then paste the `accessToken` into **Authorize** under `bearer`. The token is valid for 15 minutes.
- **Session cookie:** call `GET /api/auth/csrf` once first, so the browser has the `XSRF-TOKEN` cookie that Swagger UI copies into the `X-XSRF-TOKEN` header. Then `POST /api/auth/login`; the browser sends the session cookie from then on. `POST /api/auth/token` needs neither step, because the bearer chain has no CSRF check.

Requests that need an `Idempotency-Key` show it as a header field; any 32 lowercase hexadecimal characters work.

## Main API areas

| Area | Endpoint examples |
|---|---|
| Customers | `POST /api/customers`, `POST /api/customers/signup-completion`, `GET /api/customers/me`, `PUT /api/customers/me/password` |
| Authentication | `GET /api/auth/csrf`, `POST /api/auth/login`, `POST /api/auth/logout`, `POST /api/auth/token`, `POST /api/auth/password-reset-requests`, `POST /api/auth/password-reset`, `GET /api/auth/sessions`, `DELETE /api/auth/sessions`, `DELETE /api/auth/sessions/{id}` |
| Accounts | `POST /api/accounts`, `GET /api/accounts`, `GET /api/accounts/{accountNumber}` |
| Account lifecycle | `POST /api/accounts/{accountNumber}/freeze`, `POST .../unfreeze`, `POST .../close` |
| Deposits | `POST /api/accounts/{accountNumber}/deposits` |
| Withdrawals | `POST /api/accounts/{accountNumber}/withdrawals` |
| Transfers | `POST /api/accounts/{accountNumber}/transfers` |
| Transaction history | `GET /api/transactions`, `GET /api/transactions/{transactionReference}`, `GET /api/credit-cards/{cardReference}/transactions`, `GET /api/cards/{cardReference}/transactions` |
| FX rate locks | `POST /api/fx/rate-locks?base=USD` |
| Debit cards | `POST /api/debit-cards/{accountNumber}`, `GET /api/debit-cards`, `GET /api/debit-cards/{cardReference}` |
| Credit cards | `GET /api/credit-cards/terms`, `POST /api/credit-cards`, `GET /api/credit-cards`, `GET /api/credit-cards/{cardReference}` |
| Card lifecycle | `PATCH /api/debit-cards/{cardReference}/status/{status}`, `PATCH /api/credit-cards/{cardReference}/status/{status}` |
| Card spending limits | `PUT /api/debit-cards/{cardReference}/spending-limits`, `PUT /api/credit-cards/{cardReference}/spending-limits` |
| Card payments | `POST /api/cards/{cardReference}/payments`, `GET /api/card-authorizations` |
| Card capture and release | `POST /api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture`, `POST .../release` |
| Card refunds | `POST /api/accounts/{merchantAccountNumber}/card-refunds/{purchaseReference}` |
| Credit card repayments | `POST /api/credit-cards/{cardReference}/repayments` |
| Credit card payouts | `POST /api/credit-cards/{cardReference}/payouts` |
| Credit account closing | `POST /api/credit-cards/{cardReference}/payoff-quotes`, `POST /api/credit-cards/{cardReference}/close` |
| Credit card statements | `GET /api/credit-cards/{cardReference}/statements`, `GET /api/credit-cards/{cardReference}/statements/{statementReference}`, `GET /api/credit-cards/{cardReference}/statements/{statementReference}/lines` |
| Loans | `GET /api/loans/terms`, `GET /api/loans/preview`, `POST /api/loans`, `GET /api/loans`, `GET /api/loans/{loanReference}`, `GET /api/loans/{loanReference}/installments` |
| Loan repayments | `POST /api/loans/{loanReference}/repayments`, `PUT /api/loans/{loanReference}/repayment-account` |
| Loan payoff | `POST /api/loans/{loanReference}/payoff-quotes`, `POST /api/loans/{loanReference}/payoff` |
| Savings interest rates | `GET /api/savings/interest-rates` |
| Audit Log | `GET /api/customers/me/audit-events` |
| Admin sign-in | `POST /api/admin/auth/login`, `POST /api/admin/auth/token` |
| Admin customer views | `GET /api/admin/customers`, `GET /api/admin/customers/{customerReference}`, `.../accounts`, `.../accounts/{accountNumber}`, `.../transactions`, `.../debit-cards`, `.../credit-cards`, `.../credit-cards/{cardReference}/statements`, `.../loans`, `.../loans/{loanReference}/installments` |
| Admin finance | `GET /api/admin/transactions`, `GET /api/admin/transactions/{transactionReference}`, `GET /api/admin/internal-accounts`, `GET /api/admin/internal-accounts/{purpose}/{currency}/entries`, `GET /api/admin/money-summary` |
| Admin Audit Log | `GET /api/admin/audit-events` |

Protected endpoints require a session cookie or a bearer token; see [Authentication](#authentication). Money-movement, card issuance, card payment, card capture, card refund, credit card repayment, payout, and closing requests, loan applications, loan repayments, and loan payoffs require an `Idempotency-Key` header. Keys are kept for at least 24 hours (`idempotency.retention`) and cleaned up daily; replaying a key after it has been deleted runs as a new request. Cross-currency deposits, withdrawals, transfers, and credit card repayments, payouts, and closings can reference an FX rate lock, which can be used once and expires after five minutes. An amount that converts to less than 0.01 in the other currency, in any of these or in a card payment, capture or refund, is rejected with `400 Bad Request` (`Amount too small`); an account closing reports it as an invalid closing.

List endpoints are paginated with `page` and `size`. A `size` above 100 is capped at 100.

`503 Service Unavailable` means try again later. When the same `Idempotency-Key` is still being processed, another payment on the same card is being processed, or a database conflict outlasted the retries, it comes with `Retry-After: 1`; send the same request again with the same key. When the FX rate provider can't give current rates, it comes without the header.

Every row in a transaction list includes the `transactionReference` of the movement it belongs to. `GET /api/transactions/{transactionReference}` opens its detail, and merchants use it as the `purchaseReference` when refunding. Refund rows, on both the cardholder's and the merchant's side, carry the `purchaseReference` of the purchase they reverse.

### Authentication

There are two ways to log in, each with its own Spring Security filter chain (see [ADR 0002](docs/adr/0002-cookie-sessions-for-web-bearer-jwt-for-api.md)).

- **Web app: cookie session.** `POST /api/auth/login` with `email` and `password` returns `204 No Content` and a `NEOBANK_SESSION` cookie (HttpOnly, Secure, SameSite=Lax). The session lives in Redis and ends after 15 minutes without a request, 12 hours after sign-in however active it is (`security.session.max-lifetime`), or at `POST /api/auth/logout`, which returns `204`. A session from before the 12-hour limit existed counts its 12 hours from its next request. Logging in replaces any earlier session and CSRF token. A customer can have up to five sessions at once (see [Sessions](#sessions)).
- **API clients (Postman, scripts): bearer token.** `POST /api/auth/token` with the same body returns a JWT (`accessToken`, `tokenType`, `expiresIn`). Send it as `Authorization: Bearer <token>`. It expires after 15 minutes. Only a password change ends it earlier.
- A request with an `Authorization: Bearer` header goes to the token chain, which is stateless and needs no CSRF token. `POST /api/auth/token` goes to the token chain too, so it needs no CSRF token. Every other request, including signup, password resets, and session login, goes to the session chain.
- On the session chain, every `POST`, `PUT`, `PATCH`, and `DELETE` needs a CSRF token. `GET /api/auth/csrf` returns `204` and sets an `XSRF-TOKEN` cookie; send its value back in the `X-XSRF-TOKEN` header. Without it the request gets `403 Forbidden`.
- Without a valid session or token, a protected endpoint returns `401 Unauthorized`.
- **Admins** sign in at `POST /api/admin/auth/login` (session) or `POST /api/admin/auth/token` (bearer token), with the same rules, Login Lockout and per-IP limits as customers, and sign out at `POST /api/auth/logout`. The same email can be both a customer and an Admin, with separate sign-ins. An Admin can only call `/api/admin/**`, and a customer can call everything else: each gets `403 Forbidden` on the other's endpoints.

With Postman: call `GET /api/auth/csrf` once and sign up with the `X-XSRF-TOKEN` header, then use `POST /api/auth/token` and the bearer token for everything else.

#### Signing up

Signup is email first (see [ADR 0003](docs/adr/0003-email-first-signup.md)):

1. `POST /api/customers` with `email` returns `202 Accepted` with no body, whatever the email. A new address gets a "Finish signing up" email with a link to `{FRONTEND_BASE_URL}/signup/complete?token=...`. An address that is already a customer gets a "Someone tried to sign up with your email" notice instead, so the answer never reveals who is a customer.
2. The web app posts the token from the link to `POST /api/customers/signup-completion` with `token`, `password` (12 to 128 characters), and `fullName` (letters in any script, spaces, apostrophes, hyphens, and dots, where a dot must be followed by a space or end the name; up to 120 characters). It returns `201 Created` with the customer. The customer then logs in as usual; completing signup doesn't log in.

- The email comes from the link, never from the request, so only whoever reads that inbox can finish the signup. Until then no customer exists.
- A link works once and for 24 hours (`signup.link-ttl`). An unknown, used, or expired link gets `400 Bad Request` (`Invalid signup link`); a request that fails validation leaves the link usable.
- Asking again sends a new link; every unused link keeps working until one of them completes the signup, after which the others get `409 Conflict`.
- Emails are trimmed and lowercased with a locale-independent rule, so a Turkish system locale doesn't turn `I` into a dotless `ı`.
- The request only records the signup in the outbox, so the answer and how long it takes are the same for every email. The email is sent in the background and retried if sending fails.
- The full name appears in other customers' emails, so it can't contain line breaks, digits, links, or markup. A dot followed by a letter is refused too, so a name like `neobank.com` can't turn into a link in a mail client; `J. R. Smith` and `Martin Luther King Jr.` are fine. Names stored before this rule stay as they are.

#### Failed logins

- Five failed logins on an account, each within 15 minutes of the one before, lock it for 15 minutes from the fifth (`security.lockout.max-failed-attempts`, `security.lockout.lock-duration`). While locked, even the right password is refused. Session and token logins share the count, and a successful login resets it.
- A locked account gets the same `401` as a wrong password, and unknown emails are never counted, so the answer doesn't reveal which emails have accounts. The web app should therefore show the rule as a fixed notice rather than a count of attempts left.
- Attempts are counted in Redis before the password is checked, so parallel logins can't get more guesses than the limit.
- Emails match without regard to case, but accents count: `jose@example.com` and `josé@example.com` are different customers.

#### Rate limits per IP address

- Session and token logins share one limit of 20 requests per minute per IP address (`security.ip-rate-limit.login`). Signup, starting and completing alike, has its own limit of 10 requests per hour (`security.ip-rate-limit.registration`), and the two password-reset endpoints share another of 10 per hour (`security.ip-rate-limit.password-reset`). Each counter lives in Redis.
- An email address gets at most one signup email and one reset email every two minutes (`mail.cooldown`), however many addresses the requests come from. A request inside the cooldown gets the same `202` but sends nothing. A failed send frees the cooldown again, so the background retry still sends the email.
- Every request counts, successful or malformed ones too. The window starts with the first request and refused requests don't extend it.
- A request over the limit gets `429 Too Many Requests` with a `Retry-After` header (seconds until the window ends) and never reaches the password check, so it doesn't count toward the failed-login lock.
- IPv6 addresses are counted per `/64` network, since one customer usually controls a whole `/64`.
- A request rejected for a missing CSRF token (`403`) never reaches the rate limit and isn't counted.

#### Sessions

- `GET /api/auth/sessions` lists the customer's cookie sessions: `id`, `userAgent` (the browser's `User-Agent` at login, up to 255 characters, or `null`), `signedInAt`, `lastActiveAt`, and `current`. The current session comes first, then the most recently active. Bearer tokens aren't sessions, so they aren't listed, and a bearer request sees no session as current.
- The `id` is a SHA-256 hash of the session id, not the id itself: the session id is the cookie value, so returning it would let script on the page read the other sessions' cookies.
- `DELETE /api/auth/sessions/{id}` ends one session and returns `204`; an id that isn't one of the customer's sessions gets `404`. Ending the current session works like logging out and clears the cookie.
- `DELETE /api/auth/sessions` ends every session except the current one. From a bearer request it ends all of them.
- A customer has at most five sessions (`security.session.max-per-customer`). A login over the limit ends the least recently active session; it doesn't refuse the login, so a stolen session can't lock the owner out. Logins at the same moment can each add one session over the limit; the next login trims the list back to five.

#### Changing the password

`PUT /api/customers/me/password` with `currentPassword` and `newPassword` returns `204`.

- The new password follows the signup rules (12 to 128 characters) and must differ from the current one, otherwise `400`.
- A wrong current password gets `400` and counts as a failed login, so a stolen session can't be used to guess the password. Once the account is locked, the change gets `429 Too Many Requests` even with the right password, with a `Retry-After` header (seconds until the lock ends); the customer stays signed in. Login sends no such header, so it can't reveal which emails are customers, but here the caller is already signed in.
- A successful change resets the failed-login count, ends every other session, and moves the current session to a new id. From a bearer request it ends every session.
- Bearer tokens issued before the change stop working at once, including the token that made the change; a bearer client asks for a new token with the new password.
- How it works: each customer has a password version in the database, raised in the same transaction as every change. A session and a token carry the version from their login, and a request whose version is behind gets `401` (the session is ended). Logins read the version before checking the password, so a login racing a change ends up behind too. Sessions and tokens from before versions existed count as version 0.
- Ending a single bearer token, for example at logout, needs refresh tokens or a deny list, which aren't built yet.
- The customer gets a "Your password was changed" email, recorded in the same transaction as the change and sent in the background. A failed send doesn't affect the change and is retried.

#### Forgotten passwords

1. `POST /api/auth/password-reset-requests` with `email` returns `202 Accepted` with no body, whatever the email. The request only records it, like signup. Only an existing customer gets a "Reset your NeoBank password" email with a link to `{FRONTEND_BASE_URL}/reset-password?token=...`.
2. The web app posts the token to `POST /api/auth/password-reset` with `token` and `newPassword`. It returns `204 No Content`.

- A link works once and for 30 minutes (`password-reset.link-ttl`). It also stops working as soon as the password changes in any other way, by a change or another reset, since it carries the password version from when it was sent. A link that doesn't work gets `400 Bad Request` (`Invalid reset link`); a request that fails validation leaves it usable.
- A reset ends every session and every bearer token, clears the failed-login lock, and sends the "Your password was changed" email. The new password may be the same as the old one, since the customer doesn't know it.

### Accounts

- An account is `CURRENT` or `SAVINGS`, with an optional name.
- Its currency is chosen when it is opened and never changes.
- Account numbers are random 14-digit numbers, unique across current, savings, and credit accounts.
- Account responses show the `balance` and the `availableBalance`, which is the balance minus money held for card payments. Held money can't be spent: withdrawals, transfers, card payments, loan collections, and loan payoffs only use the available balance.
- Savings accounts earn interest and also show `savingsInterest`, see [Savings interest](#savings-interest). Cards, loans, and credit card repayments and payouts use current accounts only.
- Account responses show the `status`: `ACTIVE`, `FROZEN`, or `CLOSED`.

#### Freezing

- `POST /api/accounts/{accountNumber}/freeze` and `POST .../unfreeze` let the owner stop money from leaving the account and allow it again. Both return `200 OK` with the account. Freezing a frozen account, unfreezing an active one, or either on a closed account is rejected with `409 Conflict`.
- A frozen account rejects withdrawals, transfers out, card payments with its debit cards, credit card repayments from it, loan repayments and payoffs, and new debit cards, with `409 Conflict`. It can't take a new loan or become a loan's repayment account.
- Money still comes in: deposits, incoming transfers, refunds, card sales, and savings interest. Card payments authorized before the freeze can still be captured, released, or expire.
- Loan collection from a frozen repayment account is missed, so late fees and penalty interest apply as usual.

#### Closing

- `POST /api/accounts/{accountNumber}/close` with a `payoutAccountNumber` and an optional `lockId` closes the account for good. It needs an `Idempotency-Key`. The payout account is another of the customer's open accounts, current or savings, in any currency; a frozen one is fine.
- In one transaction it pays a savings account the interest earned so far in the current period, pays the whole balance out to the payout account as an `ACCOUNT_CLOSING_PAYOUT` transaction, closes the account's debit cards, and closes the account.
- A `lockId` (an FX rate lock whose base is the closing account's currency) is needed only when the currencies differ and there is money to pay out. A lock sent when nothing is converted is rejected with `400 Bad Request`.
- It returns `200 OK` with the `accountNumber`, `closedAt`, the `payoutAccountNumber`, and the `payout`: its `transactionReference`, the amount taken and credited with their currencies, and the `fxRate` when converted. An empty account closes without a payout, and the response leaves `payout` out.
- Closing is rejected with `409 Conflict` while the account is frozen or already closed, the payout account is closed, money is held for its card payments, card payments into it wait for capture, or an active loan repays from it. Paying out to the account itself is rejected with `400 Bad Request`, and another customer's account gives `404 Not Found`.
- **After closing.** The account stays listed with status `CLOSED` and its `payoutAccountNumber`, and its transactions stay readable. Deposits, withdrawals, and transfers to or from it are rejected with `409 Conflict`. A refund of a purchase paid from it goes to its payout account, and on along the chain of payout accounts if that one has closed since. A closed savings account shows no `savingsInterest`, and the savings interest job skips it.

### Deposits and withdrawals

- The request names the amount and the currency of the cash (`requestedCurrency`).
- The bank side is the internal settlement account in that currency. The customer's account is credited or debited in its own currency.
- When the two currencies differ, the request must include an FX rate lock whose base is the requested currency. A lock sent for a same-currency operation is rejected with `400 Bad Request`.
- A withdrawal larger than the balance is rejected with `409 Conflict`.

### Transfers

- A transfer can go to any NeoBank account by its account number, including other customers' accounts, but not to the source account itself.
- The amount is given in the request's `currency`, which can differ from both accounts. The source is debited and the destination credited, each in its own currency.
- If any of the three currencies differ, an FX rate lock with the request's currency as its base is required.
- A transfer larger than the source balance is rejected with `409 Conflict`.
- A transfer to another customer sends them a "You received" email with the credited amount in their account's currency, the sender's name, and the receiving account's name and last four digits. Transfers between a customer's own accounts send nothing.

### FX rate locks

- `POST /api/fx/rate-locks?base=USD` returns the current rates from the base currency to every supported currency, with a lock ID.
- A lock belongs to the customer who created it and prices one operation. It expires after five minutes.
- An unknown, expired, or already used lock is rejected with `409 Conflict`. Retrying a request with the same `Idempotency-Key` still returns its original result, even though its lock is used.

### Card lifecycle

New cards start as `INACTIVE`. `PATCH /api/debit-cards/{cardReference}/status/{status}` (or `/api/credit-cards/...`) moves them between statuses:

| Target status | Allowed from |
|---|---|
| `ACTIVE` | `INACTIVE` (activate) or `FROZEN` (unfreeze) |
| `FROZEN` | `ACTIVE` |
| `BLOCKED` | any status except `BLOCKED` and `CLOSED` |
| `CLOSED` | any status except `CLOSED` |

- Expired cards can only be closed.
- A card can't go back to `INACTIVE`.
- `GET /api/debit-cards` and `GET /api/credit-cards` list cards of every status, or only those given in `status`, which can be repeated: `?status=FROZEN&status=INACTIVE`.
- Other changes are rejected with `409 Conflict`. Asking for `INACTIVE` is rejected with `400 Bad Request`.

A debit card is funded by a current account; a savings account is rejected with `400 Bad Request` (`Invalid funding account`).

### Card payments

A card payment has two steps. An **authorization** holds the money on the card's linked account; nothing is posted yet. A **capture** then posts the purchase, or a **release** or **expiry** gives the hold back. See [GLOSSARY.md](GLOSSARY.md) for the terms.

- `POST /api/cards/{cardReference}/payments` authorizes a payment with debit and credit cards alike and returns `201 Created` with the authorization: its `authorizationReference`, `status`, the `amount` and `currency`, the `heldAmount` in the linked account's currency, `authorizedAt`, `expiresAt`, and once captured the `capturedAmount` and `purchaseReference`. The response's `linkedAccountNumber` is the account that holds the money.
- Only active, unexpired cards can pay. Other cards are rejected with `409 Conflict`.
- With a `merchantAccountNumber`, the payment goes to that NeoBank account and stays `AUTHORIZED` until the merchant captures or releases it. Without one, the merchant is outside NeoBank: the payment is captured at once and the money goes to the settlement account in the payment currency.
- A card can't pay into its own linked account.
- Cross-currency payments use the current rates at the time of the authorization, without a rate lock. The capture uses the same rates, whenever it happens.
- An authorization is checked against what the card's linked account can still spend (the available balance of a debit card's account, the available credit of a credit card) and then against the card's spending limits. The daily spend counts at authorization and isn't given back by a release or expiry.
- `GET /api/card-authorizations` lists the customer's authorizations on both sides, newest first, with optional `accountNumber`, `direction`, `status`, and `purchaseRefunded` filters:
  - `DEBIT` rows are outgoing, paid with one of their cards. They show the `heldAmount`, the card, and the linked account.
  - `CREDIT` rows are incoming, paid into one of their accounts with someone else's card. They show the `merchantAccountNumber` the payment went to, the amount, the card's last four digits, the times, and once captured the `capturedAmount` and `purchaseReference`, but not the payer's account or held amount.
  - A payment with their own card into their own account is listed once, as outgoing, without a `direction` filter. With `direction=CREDIT` it is listed as incoming, shown like any other `CREDIT` row.
  - Every row has `purchaseRefunded`: `true` once the captured Purchase was refunded. The authorization itself stays `CAPTURED`, since only the Purchase is refunded. `purchaseRefunded=true` keeps only those rows, `purchaseRefunded=false` keeps all others, including authorizations not captured yet, and without it both are listed. So `direction=CREDIT&status=CAPTURED&purchaseRefunded=false` lists the sales a merchant can still refund.
  - `accountNumber` keeps one of their current, savings, or credit accounts: payments with the cards on it, and payments into it. Each row is then shown from that account's side, so a payment with their own card into their own shop account is `CREDIT` under the shop account. Another customer's account, or an unknown one, gives `404 Not Found`.

#### Capture and release

- `POST /api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture` with an `amount` lets the owner of the merchant account take the money. It needs an `Idempotency-Key`. The amount is at most the authorized amount; the rest of the hold is released at once. It returns `201 Created` with the `purchaseReference`, the authorized and captured amounts, and the amount credited to the merchant account.
- An authorization is captured once. A capture over the authorized amount is rejected with `400 Bad Request`. A capture of an authorization that is already captured, released, or expired, or at or after its `expiresAt`, is rejected with `409 Conflict`.
- A capture still goes through if the card was frozen, blocked, or closed in the meantime.
- `POST .../{authorizationReference}/release` gives the whole hold back and returns `200 OK`. It needs no `Idempotency-Key`: releasing again returns the same response. Releasing a captured or expired authorization is rejected with `409 Conflict`.
- Another merchant's authorization, or an unknown one, gives `404 Not Found`.
- A merchant finds the authorizations to capture or release as `CREDIT` rows in `GET /api/card-authorizations`.
- A job runs every 10 minutes (`card-authorizations.cron`) and at startup, and expires every authorization still `AUTHORIZED` after its hold period, 7 days (`card-authorizations.hold-duration`).
- The purchase appears in the transaction lists when it is captured. Card Purchase and Card Sale rows and details show `authorizedAt` next to the capture time.

### Credit cards

- `GET /api/credit-cards/terms` shows, before issuing, what a new card gets in each currency: the credit limit, the annual interest rate, the minimum payment floor, and the late fee, plus the minimum payment percent and how many days after a statement its payment is due.
- `POST /api/credit-cards` with a `currency` issues a credit card together with a new credit account in that currency. The credit limit is the bank default for the currency, configured under `credit-account.default-credit-limits`. Customers can't change it.
- The credit account holds the debt, so it carries on when a card is frozen, blocked, or closed. Closing a card doesn't require a zero balance. To close the credit account itself, see [Closing a credit account](#closing-a-credit-account).
- Card responses include `creditLimit`, `balance` (what the customer owes), `availableCredit` (limit minus balance minus holds), `annualInterestRate`, and `nextStatementDate`.
- An authorization that would take the balance plus holds over the credit limit is rejected with `409 Conflict`. The check uses the amount held, after any FX conversion.
- A refund lowers the balance. A refund after the purchase was already repaid leaves a negative balance, a credit balance: the bank owes the customer, and the available credit is higher than the limit until it is spent.
- `POST /api/credit-cards/{cardReference}/repayments` moves money from one of the customer's current accounts to the credit account. The `amount` is in the card's currency. It works whatever the card's status, as long as the credit account is open.
- If the current account is in another currency, the request must include an FX rate lock whose base is the card's currency, and the account is debited the converted amount. A lock sent for a same-currency repayment is rejected.
- A repayment larger than the outstanding balance is rejected with `409 Conflict`, as is one larger than the current account's balance.
- Repayments appear as `CREDIT_CARD_REPAYMENT` in both the current account's history and the credit card's transactions.
- `POST /api/credit-cards/{cardReference}/payouts` with a `destinationAccountNumber` pays the whole credit balance into one of the customer's current accounts, less any credit held for card payments, so a later capture can't turn paid-out credit into debt. The request has no amount: it always pays out everything the bank can. Without a credit balance it is rejected with `409 Conflict`.
- A payout to an account in another currency needs an FX rate lock whose base is the card's currency, and the account is credited the converted amount.
- Payouts appear as `CREDIT_CARD_PAYOUT` in both the current account's history and the credit card's transactions.

### Credit card statements

- **Cycle.** Each credit account gets a statement once a month, on the day of the month it was opened, capped at the 28th. An account opened on January 31 gets statements on the 28th. A cycle runs from the previous statement date (or the opening date) up to, but not including, the next statement date.
- **Job.** A job runs every day at 00:15 UTC. It closes every account whose statement date has come, and charges the late fee on a latest statement whose due date has passed. If the job missed days, it catches up and closes each missed cycle in order. It also runs once when the application starts, so a night missed while the application was down is caught up right away. The schedule can be changed with `credit-statements.cron`, and `scheduling.enabled: false` turns scheduling off. Days are UTC.
- **Due date.** 25 days after the statement date (`credit-account.payment-due-days`). It matters twice:
  - Paying the statement's closing balance in full by the due date keeps the grace period.
  - Paying at least the minimum payment by the due date avoids the late fee.
- **Paid in full** means that repayments and refunds between the statement date and the due date (inclusive) add up to at least the closing balance. A statement with a closing balance of 0 or less is always paid in full. New purchases made in that time don't have to be paid.
- **Grace period.** It works like a switch:
  - It starts ON. While it's ON, a cycle has no interest.
  - It turns OFF when a statement isn't paid in full by its due date. That cycle and the following ones are charged interest.
  - It turns back ON after a statement is paid in full by its due date, but only from the next cycle. The cycle in which the customer paid still has interest, up to the day of the payment.
  - When a cycle closes, it has no interest only if both the previous statement and the one before it were paid in full.
- **Interest** = the sum of the daily balances × annual rate / 365, rounded to 2 decimals. The daily balance is the balance at the end of each day. A day with a credit balance counts as 0. The rate is the bank default per currency (`credit-account.default-annual-interest-rates`). Interest is added to the balance, so unpaid interest is charged interest in later cycles.
- **Interest can take the balance over the credit limit.**
- **Minimum payment** = 3% of the closing balance (`minimum-payment-percent`), at least the currency's floor (`minimum-payment-floors`, for example 25 USD), and at most the closing balance. It's 0 when the closing balance is 0 or less.
- A statement shows the period, statement date, due date, opening and closing balance, average daily balance, interest charged, minimum payment, late fee charged, and currency. `GET /api/credit-cards/{cardReference}/statements` lists them newest first, with pagination.
- **Lines.** `GET /api/credit-cards/{cardReference}/statements/{statementReference}/lines` lists the movements of the cycle, oldest first, with pagination: purchases, refunds, repayments, late fees, and the statement's own interest charge as the last line. The opening balance plus the lines always equals the closing balance.
- A statement's interest is posted just after its statement date (when the job runs), so by date it falls in the next cycle. The lines put it on the statement that charged it, and leave the previous statement's interest out.

#### Worked example

A USD card with a 24.99% annual rate, opened on January 15. Statements come on the 15th and are due 25 days later.

| Date | What happens | Grace period |
|---|---|---|
| Jan 20 | Buys 600 | ON |
| **Feb 15** | **Statement 1**: closing 600, minimum 25, due Mar 12. First cycle, no interest. | ON |
| Mar 1 | Pays 25, the minimum of statement 1, so there's no late fee. | ON |
| Mar 12 | Due date of statement 1. Only 25 of 600 paid, so not in full. | turns OFF |
| **Mar 15** | **Statement 2**: interest 11.26 (600 for 14 days, 575 for 14 days), closing 586.26, minimum 25, due Apr 9. | OFF |
| Mar 30 | Pays 586.26, statement 2 in full, before its due date. | stays OFF until the next cycle |
| **Apr 15** | **Statement 3**: residual interest 6.02 (586.26 for the 15 days until the payment, 0 after), closing 6.02, minimum 6.02, due May 10. | turns ON |
| Apr 20 | Pays 6.02, statement 3 in full. | ON |
| Apr 25 | Buys 100 | ON |
| **May 15** | **Statement 4**: no interest, closing 100, due Jun 9. The Apr 25 purchase is interest-free if paid by Jun 9. | ON |

If the customer hadn't paid the 6.02 by May 10, statement 4 would have charged interest on the whole cycle again, including the new 100 purchase, and statement 3 would have got a 6.02 late fee (the fee is capped at the minimum).

Each case in one table:

| Cycle closing | Before previous paid in full? | Previous paid in full? | Interest |
|---|---|---|---|
| Statement 1 (Feb 15) | none | none | no |
| Statement 2 (Mar 15) | none | no (statement 1 only partly paid) | yes |
| Statement 3 (Apr 15) | no (statement 1) | yes (statement 2) | yes, residual |
| Statement 4 (May 15) | yes (statement 2) | yes (statement 3) | no |

#### One closing, step by step

How statement 3 is closed on April 15:

1. The job finds the account, because its next statement date (Apr 15) has come, and locks the account row. Statement 2's minimum was paid (Mar 30), so there is no late fee to charge first.
2. **Period:** Mar 15, the date of statement 2, up to Apr 15. That's 31 days.
3. **Opening balance:** 586.26, the closing balance of statement 2.
4. **Entries in the period:** the Mar 30 repayment of 586.26. The 11.26 interest of statement 2 was also posted on Mar 15, but interest entries are skipped, because the 586.26 already includes it.
5. **Daily balances:**

   | Days | Balance | Days × balance |
   |---|---|---|
   | Mar 15 – Mar 29 (15 days) | 586.26 | 8,793.90 |
   | Mar 30 – Apr 14 (16 days) | 0.00 | 0.00 |
   | **Sum** | | **8,793.90** |

   Average daily balance = 8,793.90 / 31 = 283.67.
6. **Grace checks:**
   - Statement 1 (before the previous one): repaid between Feb 15 and Mar 12 = 25, less than 600. Not paid in full, so the grace period was OFF when this cycle started.
   - Statement 2 (previous): repaid between Mar 15 and Apr 9 = 586.26. Paid in full, so the grace period comes back next cycle.
   - One of them wasn't paid in full, so interest is charged.
7. **Interest:** 8,793.90 × 0.2499 / 365 = 6.02, posted as a `CREDIT_CARD_INTEREST` transaction.
8. **Closing balance:** 0.00 + 6.02 = 6.02.
9. **Minimum payment:** 3% of 6.02 is 0.18, raised to the 25 floor, then capped at the closing balance: 6.02.
10. **Due date:** Apr 15 + 25 days = May 10. **Next statement date:** May 15.

#### Statement lines

The lines of statements 2 and 3 from the example:

| Statement | Opening | Lines | Closing |
|---|---|---|---|
| Statement 2 (Feb 15 – Mar 15) | 600.00 | `CREDIT_CARD_REPAYMENT` 25.00 CREDIT (Mar 1), `CREDIT_CARD_INTEREST` 11.26 DEBIT (posted Mar 15) | 586.26 |
| Statement 3 (Mar 15 – Apr 15) | 586.26 | `CREDIT_CARD_REPAYMENT` 586.26 CREDIT (Mar 30), `CREDIT_CARD_INTEREST` 6.02 DEBIT (posted Apr 15) | 6.02 |

On the credit account, DEBIT raises what the customer owes and CREDIT lowers it. The 11.26 posted on Mar 15 falls inside statement 3's period by date, but it belongs to statement 2, so it is listed only there.

#### Late fee

- **When.** A statement gets a late fee when the repayments and refunds between its statement date and its due date (inclusive) add up to less than its minimum payment. The job charges it on its first run after the due date. A statement with a minimum payment of 0 never gets one.
- **Amount.** A fixed fee per currency (`credit-account.late-fees`, for example 25 USD), but never more than the missed minimum payment.
- **Once.** A statement gets at most one late fee. It shows on that statement as `lateFeeCharged`, which is 0 until a fee is charged.
- **On the next statement.** The fee is posted in the open cycle, so it appears as a `CREDIT_CARD_LATE_FEE` line on the next statement, adds to its closing balance, and is charged interest like a purchase. It can take the balance over the credit limit.
- **Catch-up.** If the job was down on the day after the due date, the fee is charged the next time the account's cycle closes (or when a payoff quote is asked for), just before the new statement is written.

In the worked example, if the customer had paid nothing by Mar 12, then on Mar 13 a 25.00 fee would have been charged for statement 1. Statement 2 would then show it as a line, with its interest and closing balance including it.

### Closing a credit account

- **Quote.** `POST /api/credit-cards/{cardReference}/payoff-quotes` returns what closing costs today: the `balance`, the `accruedInterest` from the last statement up to and including today, and the `payoffAmount`, their sum. A negative payoff amount is a credit balance the bank pays back. If a statement is due but the job hasn't run yet, the quote closes that statement first, and charges any late fee that was missed.
- Accrued interest follows the statement rules, with one addition: a previous statement that isn't due yet counts as paid, because the payoff pays it now.
- **Validity.** A quote is valid until the next midnight UTC (`expiresAt`), and only while nothing is posted to the card: a purchase, refund, repayment, or payout after the quote makes it stale. Asking for a quote changes nothing, and the account keeps working normally.
- **Close.** `POST /api/credit-cards/{cardReference}/close` with the `quoteId` and a `payoffAccountNumber`, one of the customer's current accounts, does everything in one transaction: it posts the accrued interest, writes a closing statement, takes the payoff amount from the account (or pays a credit balance into it), and closes the credit account and its card. An expired or stale quote, or a quote for another card, is rejected with `409 Conflict` and nothing changes.
- If the payoff account is in another currency, an FX rate lock whose base is the card's currency is required, as for repayments.
- While card payments are on hold, quotes and closing are rejected with `409 Conflict` (`Credit account has holds`). They work again once the holds are captured, released, or expired.
- **Closing statement.** It covers the last statement date up to and including the closing day, with a closing balance and minimum payment of 0. Its lines add up like any statement's, ending with the interest and the payoff.
- **After closing.** The card is `CLOSED`, and the credit account takes no more money movement: purchases, repayments, payouts, new quotes, and another close are rejected with `409 Conflict`. The card, its transactions, and its statements stay readable. The statement job skips closed accounts.
- **Refunds after closing.** A merchant refund of a purchase made on a closed credit card goes to the payoff account, the way a bank returns a credit that arrives after closing. If that account is closed too, the refund goes on to that account's payout account, until it reaches an open account.
- Closing only the card with `PATCH /api/credit-cards/{cardReference}/status/CLOSED` doesn't close the credit account: the debt stays and statements continue.

### Loans

A loan is a fixed amount paid out once and paid back in equal monthly installments over a fixed term at a fixed annual rate. Credit cards cover revolving credit; loans don't.

#### Applying

- `GET /api/loans/terms` shows, before applying, the term range, the most active loans, the late fee grace days and penalty margin, and for each currency the principal range, late fee, and rate bands.
- `GET /api/loans/preview` with a `currency`, `principal`, and `termMonths` shows what that loan would cost: the rate, the regular and last installment, the total interest, and the total repaid. It runs the same calculation and limit checks as applying, so a loan taken with the same values gets exactly these amounts, and it saves nothing. Values outside the limits are rejected with `400 Bad Request`, with the same messages as an application.
- `POST /api/loans` with a `principal`, a `termMonths`, a `disbursementAccountNumber`, and a `repaymentAccountNumber`. The decision is instant: an approved loan is paid out at once and returned with `201 Created`.
- Both accounts must be the customer's own open, unfrozen current accounts in the same currency, which becomes the loan's currency. They can be the same account. There is no FX on loans; a customer with money in another currency transfers it first.
- The principal must be within the currency's limits (`loan.currencies.<CCY>.min-principal` / `max-principal`, for example 500 to 50,000 USD) and the term between 6 and 60 months (`loan.min-term-months` / `max-term-months`). Otherwise the application is rejected with `400 Bad Request`.
- The annual rate depends on the currency and the term, from `loan.currencies.<CCY>.rate-bands`: the first band whose `max-term-months` covers the term. For USD, EUR, and GBP: up to 12 months 9.99%, up to 36 months 12.99%, up to 60 months 14.99%. The rate is fixed for the life of the loan.
- A customer can have at most 2 active loans (`loan.max-active-loans`), and can't take a new one while any installment is overdue. Both are rejected with `409 Conflict`. Paid-off loans don't count.

#### Repayment schedule

- The whole schedule is fixed at payout. Each installment has a due date and a principal and interest part, and the schedule never changes afterwards. Paying late adds a late fee and penalty interest on top of the installment, but doesn't change it; paying ahead doesn't reduce its interest. See [ADR 0001](docs/adr/0001-fixed-loan-repayment-schedule.md).
- Monthly rate r = annual rate / 12. Installment = principal × r / (1 − (1 + r)^−term), rounded half up to cents.
- Each month's interest part = remaining principal × r, rounded to cents, and the principal part is the rest. The last installment takes whatever principal is left, so the principal adds up exactly; it can differ from the others by a few cents.
- Installments are due monthly on the day of the month the loan was paid out, capped at the 28th, starting one month after the payout. A loan paid out on January 31 is due on the 28th of each month, so its first period is a few days shorter but still charges a full month of interest.

For example, 10,000 USD over 12 months at 9.99%, paid out on January 15:

| # | Due | Installment | Interest | Principal | Remaining |
|---|---|---|---|---|---|
| 1 | Feb 15 | 879.11 | 83.25 | 795.86 | 9,204.14 |
| 2 | Mar 15 | 879.11 | 76.62 | 802.49 | 8,401.65 |
| 3 | Apr 15 | 879.11 | 69.94 | 809.17 | 7,592.48 |
| … | | | | | |
| 11 | Dec 15 | 879.11 | 14.46 | 864.65 | 871.90 |
| 12 | Jan 15 | 879.16 | 7.26 | 871.90 | 0.00 |

The customer pays 549.37 interest in total.

#### Collection and statuses

- A job runs every day at 00:30 UTC (`loan-collections.cron`) and takes every installment that is due today or earlier from the repayment account, oldest first, each together with its late fee and penalty interest. It takes whole installments only and stops at the first one the account can't cover. A frozen repayment account pays nothing, so its installments are missed. If the job missed days, it catches up in one run. It also runs once when the application starts, so installments missed while the application was down are collected as soon as it is back.
- An installment is `SCHEDULED` before its due date, `DUE` on its due date while unpaid, `OVERDUE` from the next day while unpaid, and `PAID` once collected. The status comes from the date, so an installment shows `DUE` from midnight until the job runs.
- After the last installment is collected, the loan is `PAID_OFF`.
- A failed collection gives no error, since there's no request to answer: the installment simply stays unpaid and becomes overdue. Customers see it in the loan's `overdue` flag and the schedule, and get one "Collection failed" email per installment, at its first failed collection, with the reason (not enough money or a frozen account) and the total now needed. An installment the run stops before counts as failed too.

#### Late fee and penalty interest

- **Late fee.** An installment still unpaid more than 5 days after its due date (`loan.late-fee-grace-days`) owes a fixed late fee: 25 USD, EUR, or GBP, or 750 TRY (`loan.currencies.<CCY>.late-fee`), capped at the installment itself. An installment due on March 5 owes it from March 11. It's charged once per installment.
- **Penalty interest.** Every day an installment is overdue adds simple interest on the installment amount, at the loan's rate plus 5 points (`loan.penalty-interest-margin`): installment × (rate + margin) ÷ 365 × days overdue, rounded half up to cents. It counts from the due date and has no cap. It's never charged on fees or on penalty interest, and each overdue installment adds up its own.
- Both are charged only when the installment is paid, together with it: by the job, the pay button, or a payoff. Until then, the installment list shows what's owed so far.

For example, installment 1 of the loan above (879.11, due February 15) collected on February 25, 10 days late:

| | Amount |
|---|---|
| Installment | 879.11 |
| Late fee (more than 5 days late) | 25.00 |
| Penalty interest: 879.11 × 14.99% ÷ 365 × 10 | 3.61 |
| **One `LOAN_REPAYMENT` line** | **907.72** |

#### Paying manually

- `POST /api/loans/{loanReference}/repayments` with a `scope` collects right away instead of waiting for the job:
  - `DUE_AND_OVERDUE` pays every installment that is due or overdue.
  - `DUE_OVERDUE_AND_CURRENT` also pays the current period's installment, the next one due, ahead of time. Only one period can be paid ahead; to pay more, pay the loan off.
- There is no amount: the bank adds up what the scope covers, including late fees and penalty interest. It's all or nothing. If the repayment account can't cover the total, nothing is paid and the request is rejected with `409 Conflict`. Nothing to pay, or a paid-off loan, is rejected with `409 Conflict` too.
- A prepaid installment is skipped by the job on its due date. The schedule and its interest don't change.
- The loan shows what each scope would take today, in `dueAndOverdueAmount` and `dueOverdueAndCurrentAmount`, worked out the same way as the repayment. Penalty interest grows daily, so the amounts can rise the next day. They are 0 when there is nothing to pay, and on a paid-off loan.
- Repeating a request with the same `Idempotency-Key` returns the loan's current state without paying again.

#### Paying off early

- **Quote.** `POST /api/loans/{loanReference}/payoff-quotes` returns what paying the whole loan off costs today:
  - `overdueAmount`: the installments whose due date has passed
  - `lateFees` and `penaltyInterest`: what those overdue installments owe on top, so far
  - `currentInstallmentAmount`: the current period's installment in full, interest included. A period runs until its due date, so on a due date that's the installment due today, and nothing of the next period is charged. If the current installment was paid ahead, it's 0.
  - `remainingPrincipalAfterInstallments`: the principal of every later installment, without interest
  - `payoffAmount`: their sum. There is no early-repayment fee.
- The quote is valid until midnight UTC. It becomes stale as soon as anything is collected from the loan, and then has to be asked for again.
- **Payoff.** `POST /api/loans/{loanReference}/payoff` with the `quoteId` and an optional `payoffAccountNumber`, another of the customer's current accounts in the loan's currency. Without it, the repayment account pays. The account is used only for this payoff; the repayment account doesn't change.
- It's all or nothing: the whole payoff amount is taken as one `LOAN_PAYOFF` transaction and the loan becomes `PAID_OFF`. Every installment then shows `PAID`, including the ones that were settled only by the payoff. An expired, stale, or unknown quote, too little money, or a paid-off loan is rejected with `409 Conflict`, another kind of account or currency with `400 Bad Request`, and an account that doesn't exist or isn't the customer's with `404 Not Found`. Nothing changes in any of these cases.
- Repeating a request with the same `Idempotency-Key` returns the loan's current state without paying again.

For example, the loan above with installments 1 to 3 paid, paid off on April 25, 10 days into the 4th period:

| | Amount |
|---|---|
| Current installment (#4: 815.90 principal + 63.21 interest) | 879.11 |
| Principal of installments 5 to 12 | 6,776.58 |
| **One `LOAN_PAYOFF` line** | **7,655.69** |

The interest of installments 5 to 12, 256.35 in all, is never charged.

#### Viewing and changing a loan

- `GET /api/loans` lists the customer's loans, newest first, with the `installmentAmount`, `outstandingPrincipal`, the `nextDueDate` and `nextInstallmentAmount` (the oldest unpaid installment), and an `overdue` flag.
- `GET /api/loans/{loanReference}` adds the payout and repayment account numbers. `GET /api/loans/{loanReference}/installments` returns the schedule with each installment's status, `lateFee`, and `penaltyInterest` (owed so far while unpaid, charged once paid), 12 per page by default, in order. A paid installment carries the `repaymentTransactionReference` of the `LOAN_REPAYMENT` that paid it, which opens with `GET /api/transactions/{transactionReference}`; it's null for installments settled by a payoff.
- `PUT /api/loans/{loanReference}/repayment-account` with an `accountNumber` moves collection to another of the customer's current accounts in the loan's currency, from the next collection on. It's rejected with `400 Bad Request` for another kind of account or currency and with `409 Conflict` for a paid-off loan. The payout account never changes.
- Another customer's loan gives `404 Not Found`.
- In account history, the payout shows as `LOAN_DISBURSEMENT`, each collected installment as one `LOAN_REPAYMENT` with its `installmentNumber` (its late fee and penalty interest included), and a payoff as one `LOAN_PAYOFF`. Their details add the `loanReference`, the installment of a repayment, and the breakdown of a payoff (see [Transaction detail](#transaction-detail)).

### Savings interest

A savings account is easy access: money goes in and out at any time, nothing is locked, and the rate is variable. It earns interest on each day's balance, paid into the account once a month.

#### Rates

- Each currency has an interest rate schedule: an effective date, a minimum balance, and tiers. A tier is a band of the balance with its own annual rate. The first band starts at 0 and the last one has no upper limit.
- A schedule applies from its effective date on, until the next schedule of the same currency takes effect. Days before a currency's first schedule earn nothing.
- `GET /api/savings/interest-rates` returns the schedule in force today for every currency. The seeded schedules, in force from 2026-12-04:

| Currency | Minimum balance | Tiers |
|---|---|---|
| TRY | 2,500 | 35% up to 50,000, 40% from 50,000 to 250,000, 45% above 250,000 |
| USD, EUR, GBP | 250 | 0.5% up to 10,000, 1.5% above 10,000 |

- To change rates, add a new schedule with a later effective date in an insert-only Flyway migration. Old schedules stay, because paid periods point at them.

#### Earning

- **Daily balance.** The balance at the end of each day, UTC. Money that comes in and goes out on the same day earns nothing.
- **Minimum balance.** A day below the minimum earns nothing. A day at or above it earns on the whole balance.
- **Tiers.** Each tier earns only on the part of the balance inside its band. With 60,000 TRY, 50,000 earns 35% and the 10,000 above it earns 40%.
- **Daily interest** = the part of the balance in the tier × the tier's annual rate / 365, also in leap years.
- **Breakdown.** A period's interest is split into one line per schedule and tier it used. Each line adds up its days at full precision and is rounded down to cents once. The payment is the sum of the lines, so the breakdown always adds up to it. Cents lost to rounding aren't carried over.
- When a schedule takes effect in the middle of a period, its lines carry the dates it applied: one set of lines up to the change and another from it.

#### Payment

- **Payment day.** The day of the month the account was opened, capped at the 28th. An account opened on January 31 is paid on the 28th.
- **Period.** From one payment day up to, but not including, the next. The first period starts on the day the account was opened. Interest paid on a payment day is part of that day's balance, so it earns interest from then on.
- **Job.** A job runs every day at 01:00 UTC and once at startup, and pays every finished period, each with its own record, even when it earned 0.00. Only interest above 0.00 is posted, as a `SAVINGS_INTEREST` transaction. The schedule can be changed with `savings-interest.cron`.
- **Catch-up.** If the job missed days, it pays each missed period separately, in order. The payment is posted on the day it runs, while its record keeps the real period dates.
- **Older accounts.** A savings account opened before its currency's first schedule keeps its own payment day. Periods that end on or before the day the schedule takes effect are skipped without a record, and the first period that overlaps it earns only from the effective date.

#### Worked example

A TRY savings account opened on January 15 with 60,000. On February 4 the customer withdraws 58,000, leaving 2,000, below the minimum.

| Days | Daily balance | Earns |
|---|---|---|
| Jan 15 – Feb 3 (20 days) | 60,000 | 50,000 at 35% and 10,000 at 40% |
| Feb 4 – Feb 14 (11 days) | 2,000 | nothing, below the 2,500 minimum |

On February 15 the job pays the period Jan 15 – Feb 15:

| Line | Calculation | Amount |
|---|---|---|
| Tier from 0 at 35% | 50,000 × 0.35 / 365 × 20 = 958.904... | 958.90 |
| Tier from 50,000 at 40% | 10,000 × 0.40 / 365 × 20 = 219.178... | 219.17 |
| Payment | sum of the lines | 1,178.07 |

#### What the customer sees

- A savings account's response adds `savingsInterest`: the `accruedInterest` of the current period so far (up to yesterday), its `accruedBreakdown` with the same lines and rounding as the payment, each with its rate and dates, and the `nextPaymentDate`. Current accounts don't have it, and neither does a savings account whose currency has no schedule in force yet.
- A finished period the job hasn't paid yet, for example before 01:00 on the payment day, isn't counted as accrued; the job pays it.
- The payment appears as `SAVINGS_INTEREST` in the account's history. Its detail adds the `periodStart`, `periodEnd`, and `breakdown` (see [Transaction detail](#transaction-detail)).

### Transaction history

| Endpoint | Lists | Filters |
|---|---|---|
| `GET /api/transactions` | The customer's current and savings accounts, or one of them: deposits, withdrawals, transfers, debit card purchases and refunds, credit card repayments and payouts, loan payouts, repayments, and payoffs, savings interest, and account closing payouts | `accountNumber`, `type`, `direction`, `requestedCurrency`, `dateFrom`/`dateTo`, `appliedMin`/`appliedMax` |
| `GET /api/credit-cards/{cardReference}/transactions` | The whole credit account, for any period including the open cycle: purchases, refunds, repayments, payouts, interest, late fees, and the repayment or payout that closes the account | `type`, `dateFrom`/`dateTo` |
| `GET /api/cards/{cardReference}/transactions` | Purchases and refunds made with one card, debit or credit. Other cards on the same account and other movements are left out | `dateFrom`/`dateTo` |
| `GET /api/credit-cards/{cardReference}/statements/{statementReference}/lines` | One closed statement, see [Credit card statements](#credit-card-statements) | none |

- Results are paginated. They are newest first by default, except statement lines, which are oldest first.
- They can be sorted by `createdAt` or `appliedAmount`, one field at a time. Rows with the same value are ordered by their ID in the same direction.
- `dateFrom` is inclusive and `dateTo` exclusive.
- A card that doesn't exist or belongs to another customer gives `404 Not Found`.
- `direction` is `DEBIT` (money out, or more owed on a credit card) or `CREDIT` (money in, or less owed). For example, `?type=CARD_PURCHASE&direction=CREDIT` lists a merchant's sales.

#### Rows

A row is one movement on one of the customer's accounts: its amount, currency, and balance after, the requested amount and currency, and the time. A row adds at most one label that says what it was, and only where the type alone doesn't. References and everything else are in the detail.

| Row | Type and side | Adds |
|---|---|---|
| Card Purchase | `CARD_PURCHASE`, the cardholder paying | `authorizedAt`, `merchantName`, `refunded` |
| Card Sale | `CARD_PURCHASE`, the merchant account receiving | `authorizedAt`, `refunded` |
| Card Refund | `CARD_REFUND`, the cardholder paid back | `merchantName`, `purchaseReference` |
| Sale Refund | `CARD_REFUND`, the merchant account paying back | `purchaseReference` |
| Transfer | `TRANSFER` or `ACCOUNT_CLOSING_PAYOUT`, either side | `counterpartyName`, the owner of the other account. The recipient's row leaves out the requested amount and currency |
| Loan repayment | `LOAN_REPAYMENT` | `installmentNumber` |
| Anything else | | nothing |

`refunded` is true once the purchase was refunded. `purchaseReference` is the `transactionReference` of the purchase's row.

### Transaction detail

`GET /api/transactions/{transactionReference}` returns one transaction from the viewer's side:

- **Common part.** The reference, type, status, time, note, requested amount and currency, the FX rates for cross-currency transactions (the source and destination currency, each with its rate per unit of the requested currency), and the viewer's own entries: account number, direction, amount, currency, and balance after. When the viewer owns both sides, as in a transfer between their own accounts, both entries are shown.
- A transaction with no entry on the viewer's accounts or credit accounts gives `404 Not Found`, the same as an unknown reference. So do the bank's internal loan charges (`LOAN_INTEREST`, `LOAN_LATE_FEE`, `LOAN_PENALTY_INTEREST`), which are already part of the repayment or payoff that included them.

Each type adds its own fields:

| Type | Adds |
|---|---|
| Transfer and account closing payout | `counterparty`: the other account's number and its owner's full name. For a transfer between own accounts, the sender sees the recipient account |
| Card Purchase | `authorizedAt`, `merchantName`, `cardReference`, `cardLastFourDigits`, and `refundReference` once refunded |
| Card Sale | `authorizedAt`, and `refundReference` once refunded. No card data |
| Card Refund | `merchantName`, `cardReference`, `cardLastFourDigits`, `purchaseReference` |
| Sale Refund | `purchaseReference` |
| Loan disbursement | `loanReference` |
| Loan repayment | `loanReference` and the `installment`: number, due date, principal, interest, amount, and the late fee and penalty interest it was charged |
| Loan payoff | `loanReference`, the `principal`, `interest`, `lateFee`, and `penaltyInterest` it paid, which add up to the payoff amount, and the `installments` it settled |
| Credit card interest and late fee | `statementReference` of the statement that charged it |
| Savings interest | `periodStart`, `periodEnd` (exclusive), and the `breakdown`: one line per tier with its `lowerLimit`, `annualRate`, `startDate`, `endDate`, and `amount` |
| Deposit, withdrawal, credit card repayment and payout | nothing |

If a cardholder buys at a merchant account they own too, they see the Card Purchase.

### Card spending limits

- Every card has a per-transaction limit and a daily limit, in the currency of its linked account.
- New cards get the bank's default limits for that currency. Defaults and maximums are configured per currency under `card.limits` and validated at startup.
- Customers can change both limits with `PUT /api/debit-cards/{cardReference}/spending-limits` (or `/api/credit-cards/...`), up to the bank maximum. Limits of closed or blocked cards can't be changed.
- On a credit card, spending limits are separate from the credit limit and aren't checked against it. A payment must fit all of them.
- A payment is checked at authorization against the amount held, after any FX conversion. A payment over either limit is rejected with `409 Conflict` and nothing is recorded.
- The day runs from midnight to midnight UTC.
- Refunds, releases, and expiries don't give back daily limit.
- Card responses include `spendingLimits` with both limits, `spentToday`, and the currency.

### Audit Log

- Every sign-in, sign-out and failed sign-in of an existing customer, the start of a Login Lockout, password changes and resets, ended sessions, account freezes, unfreezes and closings, card status and spending limit changes, credit account closings and loan repayment account changes are recorded, with the time, the IP address and the user agent. Sign-ins with unknown emails aren't.
- Changes record what it was before and after in `details`, as `from` and `to`.
- Money movements aren't repeated in the Audit Log; they are in the transactions.
- `GET /api/customers/me/audit-events` gives the customer their own events, newest first. Admins' views of their data aren't shown to them.
- Events are never changed or deleted.

### Admin area

Admins read; they don't change anything through the API. Everything under `/api/admin` is read-only and recorded in the Audit Log: opening one record is one `RECORD_VIEWED` event with its reference, and a list or search is one `RECORDS_SEARCHED` event with its filters, never one per row. Each event names the customer it was about.

- **Customers:** `GET /api/admin/customers?query=` searches by email or name. A customer's profile, accounts, transactions, cards, credit card statements and their lines, loans and installments are shown exactly as the customer sees them.
- **Every transaction:** `GET /api/admin/transactions` lists every transaction in the bank, the bank's own included, filtered by `type`, `status`, `requestedCurrency`, `dateFrom`, `dateTo` and `customerReference`. `GET /api/admin/transactions/{transactionReference}` shows every posting with its account and owner, or the purpose of the bank's own account. Viewing a transfer between two customers records one event for each of them.
- **The bank's own accounts:** `GET /api/admin/internal-accounts` lists each internal account with its projected balance, and `GET /api/admin/internal-accounts/{purpose}/{currency}/entries` its postings, newest first.
- **Money summary:** `GET /api/admin/money-summary?from=&to=` gives, per currency, the money that came in and went out through the settlement accounts, interest income, fee income, interest paid and the net. It is summed from the postings, so it never lags, and lists every currency the bank holds, with zeros when nothing moved.
- **Audit Log:** `GET /api/admin/audit-events` searches every customer's and Admin's events, filtered by `customerReference` (the customer's own events and Admin views about them), `adminEmail`, `eventType`, `dateFrom` and `dateTo`. Its events also show who did each one.

## Known limitations

- Admins can only read. Approving requests or changing anything for a customer isn't possible through the API.
- An Admin's password can only be changed by editing configuration and redeploying, and a forgotten one can't be reset by email.
- There are no Admin roles: every Admin can see everything.
- Every Admin view is its own Audit Log row; nothing groups an Admin's views yet.
- Only purchases paid to a merchant account inside NeoBank can be refunded through the API. In real card networks, refunds of purchases at outside merchants reach the issuing bank through the network (for example Visa or Mastercard), not from the merchant; that path is not simulated.
- Refunds are full refunds only.
- An authorization is captured once, at most for the authorized amount. Incremental authorizations and several partial captures aren't supported.
- Payments to merchants outside NeoBank are captured at once, because there is no card network to capture them later.
- A cross-currency payment keeps the rates of its authorization, even if it is captured days later.
- Authorizations made before the hold period was changed keep their original `expiresAt`.
- Bearer tokens can't be revoked or refreshed; they are valid until they expire after 15 minutes.
- Anyone who knows a customer's email can lock their login for 15 minutes with five wrong passwords. Existing sessions keep working. The per-IP limit doesn't stop this for one customer (five tries fit easily in it); it only slows locking many customers from one address.
- The client IP is the connection's address. `X-Forwarded-For` isn't trusted, so behind a proxy or load balancer every request would share the proxy's limit until the trusted proxy is configured.
- Customers behind one shared address, such as an office network or a mobile carrier, share its limits.
- The daily card limit resets at midnight UTC for every customer; there is no per-customer time zone.
- A payment already in progress uses the limits it read. A limit change made at the same moment applies from the next payment.
- Interest is posted when the job closes the cycle. If the job was down, the catch-up posts it late, though the amounts are the same.
- A late fee charged by a catch-up is posted after the next statement date, so it appears one statement later than usual.
- The interest rate is the bank default per currency and can't be changed per account.
- Repaying more than the outstanding balance is rejected rather than turned into a credit balance.
- Each credit card has its own credit account. Supplementary cards on a shared credit account are not supported.
- A loan can be paid one period ahead or paid off in full, but not partly paid off.
- Penalty interest uses a 365-day year, also in leap years.
- A loan's rate depends only on its currency and term, not on the customer.
- Emails go out for signup, password resets and changes, transfers from other customers, and failed loan collections. There are no in-app notifications, and an email isn't marked as delivered anywhere.
- Emails are sent at least once: a crash between sending and recording the event as handled sends it again.
- An event that keeps failing waits in its dead-letter topic for 14 days; there is no tool to replay it yet.
- An internal account's projected balance can lag behind its entries for a moment, and while the consumer is down it falls behind until it is back.
- Reconciliation only logs what it finds; nothing alerts on it.
- Kafka runs as one node without replication, so losing its disk loses events not yet consumed. The outbox keeps published events for 7 days, but nothing republishes them automatically.
- Full names from before the name rule aren't checked or cleaned.
- Two reset links for one customer used at the same instant can both pass the password-version check, and the later reset wins. The mail cooldown keeps such links at least two minutes apart. A link gets the password version when it is sent, not when it was asked for, so a password change in between doesn't end it.
- Signup and reset links live only in Redis. If Redis loses its data, unused links stop working and the customer asks for a new one.
- The SMTP connection has no username, password, or TLS settings yet; a real mail provider needs them.
- Savings interest is paid gross: no withholding tax.
- The FX clearing balances are not revalued and no FX profit or loss is booked: rounding and rate changes, such as a refund at a worse rate than its purchase, simply stay in the clearing balances. Cross-currency transactions from before the clearing accounts existed keep their two entries.
- Savings rates are per currency, not per customer or account, and time deposits aren't supported.
- Cents lost when a savings interest line is rounded down aren't carried over.
- A rate schedule can't be back-dated; the database doesn't check it, and the code relies on it.
- A catch-up posts missed savings interest late, on the day it runs. Interest of a missed period then only earns interest from that day, so the following missed period earns a little less than if it had been paid on time.

## Tests

The test suite includes domain and service tests, controller tests, REST-client tests, PostgreSQL, Redis, and Mailpit integration tests for signup, password resets, password-changed emails and the mail cooldown (including failed sends, through Mailpit's chaos mode), session login, logout, CSRF, the failed-login lock (including parallel logins) and the per-IP rate limits and for the FX rate lock and payoff quote caches, and PostgreSQL integration tests for rollback, idempotency, and concurrent money movement, card payments, captures, releases and expiry, card refunds, card spending limits, credit limits, credit card repayments and payouts, credit card statements (including concurrent closings of the same statement), late fees, payoff quotes and credit account closing, loan applications (including parallel applications at the limit), the loan schedule, loan collection and manual repayments (including the job and a payment at the same time), loan late fees and penalty interest, loan payoff quotes and payoffs, savings interest (calculation, payment and catch-up, the account fields, the rates endpoint, and the transaction detail), and the transaction lists, Kafka integration tests for the outbox publisher, the internal account projection (parallel deposits in one currency, a redelivered event applied once, and dead-lettering), the transfer and failed-collection emails, and the auth emails through the outbox, Admin sign-in and the admin views, the Audit Log (including the views and searches it records), the maximum session lifetime, races between transfers that together overdraw an account, between a capture and a release, and between a loan payoff and the collection job, plus reconciliation tests, contract tests that pin each event's JSON, and a test that the OpenAPI description renders, stays public, and documents every area.

```bash
bash mvnw test
```

PostgreSQL, Redis, and Mailpit start once per test run and are shared by every Spring test context: each context gets its own empty database, and Redis is emptied before every test. Kafka still starts once per context.

GitHub Actions runs `./mvnw -B verify`, Testcontainers included, on every pull request and every push to `main`.
