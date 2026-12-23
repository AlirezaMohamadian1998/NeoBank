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
- Deposits and withdrawals (simulated as cash at an ATM), and account-to-account transfers, including cross-currency operations
- Short-lived, customer-scoped, single-use FX rate locks for cross-currency money movement
- Debit card issuance, credit cards opened by an approved Application, retrieval, lifecycle management (activate, freeze, block, close), and a replacement for a blocked or closed credit card on the same credit account
- Card payments in two steps, through one endpoint for both card types: an authorization holds the money, then a merchant account inside NeoBank captures all or part of it or releases it. Payments to external merchants, through settlement accounts, are captured at once. Holds that are never captured expire after 7 days
- Available balance and available credit that leave out money on hold
- Credit cards backed by a credit account with a credit limit set by an Admin, raised through a Credit Limit Increase and lowered by the customer at any time, repayments from current accounts (cross-currency with an FX rate lock), credit balances after refunds, and payouts of a credit balance to a current account
- Closing a credit account with a payoff quote: the balance plus interest up to the day, valid until midnight while the amount stays the same, paid off and closed in one step
- Monthly credit card statements with a minimum payment, interest on the average daily balance with a grace period, and a late fee when the minimum payment is missed, run by a daily scheduled job
- Applications for a loan, a credit card, or a higher credit limit: one pending per kind, valid for 30 days, cancellable by the customer, and approved or declined by an Admin with a reason the customer sees. Approval re-checks the accounts and declines on its own if one was frozen or closed since, and every decision is emailed
- Installment loans: approved by an Admin, payout to a current account, a fixed repayment schedule of equal monthly installments, daily automatic collection, a pay button for due, overdue, and the next installment, late fees and penalty interest on late installments, and early payoff with a quote
- Full refunds of card purchases by the merchant account's owner, at current FX rates for cross-currency purchases
- Per-transaction and daily card spending limits, with bank defaults and maximums per currency that customers can adjust
- Paginated and filterable transaction history for current accounts, credit accounts, and single cards, plus the lines of each Credit Statement and the repayment schedule of each loan, with when each installment was paid and how many days late, and each statement's payments and Statement Payment Outcome
- A detail view of every transaction from the viewer's side: the counterparty of a transfer, the card behind a purchase, the installment behind a loan repayment, the breakdown of a loan payoff, and the statement behind a credit card charge, and the period and per-tier breakdown of a savings interest payment
- Double-entry ledger postings with internal settlement accounts, where every currency balances on its own: cross-currency movements go through a per-currency FX clearing account
- Internal accounts that take postings without a shared balance row, so parallel deposits, withdrawals, and card payments in one currency don't conflict: their balances are projected from the entries through Kafka
- A transactional outbox that publishes domain events to Kafka, idempotent consumers with retries and dead-letter topics, and a nightly reconciliation of every balance and transaction
- Emails for a transfer received from another customer, a failed loan collection, and each Application decision, sent through the outbox like the signup and password emails
- In-app Inbox: Notifications for money movements, card authorizations and reversals, Credit Statements, Payment Reminders, and Failed Collections, with unread counts, mark-as-read, and a 90-day cleanup job
- Idempotent money-movement and card requests
- Optimistic concurrency control with automatic retries and transactional rollback guarantees, plus pessimistic locks so a purchase can be refunded only once and an authorization captured, released, or expired only once
- Database versioning with Flyway
- Open Exchange Rates integration behind a provider abstraction, with cached and normalized rates
- An OpenAPI description of every endpoint, with Swagger UI: each request and response field, every error the endpoint can return, and both ways to sign in
- An Audit Log, kept forever, of sign-ins and failed sign-ins, password changes and resets, ended sessions, and changes to accounts, cards and loans, with the IP address and user agent. Customers read their own events
- An admin area for Admins, who are set in configuration and sign in separately from customers: deciding Applications with each customer's Credit History (how they repaid every loan and credit card) and monthly cash flow in front of them, read-only views of every customer's profile, accounts, credit accounts, cards, statements, loans and transactions, every transaction in the bank with all its postings, the bank's own accounts, a money summary per currency, and a search over the whole Audit Log. Every view and search of this data is itself recorded
- An operations view for Admins: every run of each scheduled job and whether a job is overdue, events waiting to be sent to Kafka, and dead letters with a retry. A job run that fails or skips items is emailed to the Admins
- Health probes for the hosting platform, with each dependency's status and the running build shown only to Admins, and a request id and one log line for every request

## Architecture

A Spring Boot monolith organized by feature package. JPA entities carry their own domain rules; services coordinate them.

```mermaid
flowchart LR
    web[Web app] -->|session cookie| app
    api[API clients] -->|bearer token| app
    app[NeoBank<br/>Spring Boot monolith]
    app <--> pg[(PostgreSQL<br/>accounts, ledger, customers, outbox)]
    app <--> redis[(Redis<br/>sessions, rate limits, FX locks, quotes, job locks)]
    app <-->|events| kafka[[Kafka]]
    app -->|exchange rates| fx[FX provider]
    app -->|emails| mail[Email provider]
```

- **Double-entry ledger.** Every balance change goes through `LedgerPostingService`, and a `BankTransaction` completes only when its debits equal its credits in every currency. Each ledger account has optional minimum and maximum balances: overdraft and credit limits are the same check ([ADR 0004](docs/adr/0004-double-entry-ledger-with-balance-bounds.md)).
- **Cross-currency through FX clearing accounts.** A cross-currency movement posts four entries, so every currency balances on its own ([ADR 0005](docs/adr/0005-fx-through-clearing-accounts.md)).
- **Concurrency.** Optimistic locking with automatic retries on ledger rows, and pessimistic row locks where an operation must happen once, such as a capture, a refund, or a decision on an Application ([ADR 0006](docs/adr/0006-optimistic-locking-with-retries.md)).
- **Card payments as holds.** An authorization reserves money without posting; a capture posts it, a release or expiry gives it back ([ADR 0007](docs/adr/0007-card-authorization-as-a-hold.md)).
- **Idempotency.** Money-moving requests carry an `Idempotency-Key`, scoped to the customer, and a retry replays the first result ([ADR 0008](docs/adr/0008-idempotency-keys-per-customer.md)).
- **Outbox and Kafka.** Domain events are written in the same transaction as the change and published to Kafka. Consumers are idempotent, with retries and dead-letter topics. The bank's own accounts are append-only, with balances projected from their entries ([ADR 0012](docs/adr/0012-append-only-internal-accounts.md)), and a nightly job reconciles every balance and transaction.
- **Scheduled jobs.** Statements, payment reminders, loan collections, and savings interest run daily and hold expiry every 10 minutes, each locked with ShedLock across instances, and they catch up at startup after downtime. Every run is stored with its outcome.
- **Derived state over stored flags.** Installment statuses, expired Applications, and Statement Payment Outcomes are worked out from dates and the ledger, not kept in columns that could drift.
- **Shared state in Redis.** Sessions, rate limits, FX rate locks, payoff quotes, and job locks ([ADR 0009](docs/adr/0009-redis-for-shared-state.md)). PostgreSQL and Flyway hold everything else ([ADR 0010](docs/adr/0010-postgresql.md)).
- **Two sign-in chains.** Cookie sessions for the web app and bearer JWTs for API clients ([ADR 0002](docs/adr/0002-cookie-sessions-for-web-bearer-jwt-for-api.md)); Admins come from configuration ([ADR 0013](docs/adr/0013-admins-from-configuration.md)) and decide Applications by hand ([ADR 0014](docs/adr/0014-admins-decide-applications-without-credit-policy-checks.md)).
- **Failing fast.** Calls to Redis, the database, Kafka, and the FX provider have time limits, and the FX provider isn't called for a while after repeated failures.
- **One application on purpose.** A money movement commits in one database transaction, which services with their own databases would lose. [ADR 0015](docs/adr/0015-one-application-instead-of-microservices.md) says when and where we would split it, and [What we left out](docs/architecture.md#what-we-left-out) what production would need.

The full implementation notes, locks and job details included, are in [docs/architecture.md](docs/architecture.md), and every decision record is in [docs/adr](docs/adr).

## Technology stack

- Java 21 and Spring Boot 4
- Spring MVC, Spring Security, OAuth2 Resource Server, and JWT
- Spring Session and Redis
- Apache Kafka (single KRaft node) and Spring for Apache Kafka
- Spring Mail, with Mailpit as the local mail server
- Spring Data JPA and Hibernate
- PostgreSQL and Flyway
- Spring `RestClient` and Open Exchange Rates
- Caffeine cache and Resilience4j
- Spring Boot Actuator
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
| Transaction history | `GET /api/transactions`, `GET /api/transactions/{transactionReference}`, `GET /api/credit-accounts/{accountNumber}/transactions`, `GET /api/cards/{cardReference}/transactions` |
| FX rate locks | `POST /api/fx/rate-locks?base=USD` |
| Debit cards | `POST /api/accounts/{accountNumber}/debit-cards`, `GET /api/debit-cards`, `GET /api/debit-cards/{cardReference}` |
| Credit accounts | `GET /api/credit-accounts`, `GET /api/credit-accounts/{accountNumber}`, `PUT /api/credit-accounts/{accountNumber}/credit-limit` |
| Credit cards | `GET /api/credit-cards/terms`, `GET /api/credit-cards`, `GET /api/credit-cards/{cardReference}`, `POST /api/credit-cards/{cardReference}/replacement` |
| Card lifecycle | `PATCH /api/debit-cards/{cardReference}/status/{status}`, `PATCH /api/credit-cards/{cardReference}/status/{status}` |
| Card spending limits | `PUT /api/debit-cards/{cardReference}/spending-limits`, `PUT /api/credit-cards/{cardReference}/spending-limits` |
| Card payments | `POST /api/cards/{cardReference}/payments`, `GET /api/card-authorizations`, `GET /api/card-authorizations/{authorizationReference}` |
| Card capture and release | `POST /api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture`, `POST .../release` |
| Card refunds | `POST /api/accounts/{merchantAccountNumber}/card-refunds/{purchaseReference}` |
| Credit account repayments | `POST /api/credit-accounts/{accountNumber}/repayments` |
| Credit account payouts | `POST /api/credit-accounts/{accountNumber}/payouts` |
| Credit account closing | `POST /api/credit-accounts/{accountNumber}/payoff-quotes`, `POST /api/credit-accounts/{accountNumber}/close` |
| Credit statements | `GET /api/credit-accounts/{accountNumber}/statements`, `GET /api/credit-statements/{statementReference}`, `GET /api/credit-statements/{statementReference}/lines` |
| Applications | `POST /api/loan-applications`, `POST /api/credit-card-applications`, `POST /api/credit-accounts/{accountNumber}/credit-limit-increases`, `GET /api/applications`, `GET /api/applications/{applicationReference}`, `POST /api/applications/{applicationReference}/cancel` |
| Loans | `GET /api/loans/terms`, `GET /api/loans/preview`, `GET /api/loans`, `GET /api/loans/{loanReference}`, `GET /api/loans/{loanReference}/installments` |
| Loan repayments | `POST /api/loans/{loanReference}/repayments`, `PUT /api/loans/{loanReference}/repayment-account` |
| Loan payoff | `POST /api/loans/{loanReference}/payoff-quotes`, `POST /api/loans/{loanReference}/payoff` |
| Savings interest rates | `GET /api/savings/interest-rates` |
| Inbox | `GET /api/customers/me/notifications`, `GET /api/customers/me/notifications/unread-count`, `POST /api/customers/me/notifications/{notificationReference}/read`, `POST /api/customers/me/notifications/read-all` |
| Audit Log | `GET /api/customers/me/audit-events` |
| Admin sign-in | `POST /api/admin/auth/login`, `POST /api/admin/auth/token` |
| Admin customer views | `GET /api/admin/customers`, `GET /api/admin/customers/{customerReference}`, `.../accounts`, `.../accounts/{accountNumber}`, `.../transactions`, `.../debit-cards`, `.../credit-cards`, `.../credit-accounts`, `.../credit-accounts/{accountNumber}`, `.../credit-accounts/{accountNumber}/statements`, `.../credit-statements/{statementReference}`, `.../credit-statements/{statementReference}/lines`, `.../loans`, `.../loans/{loanReference}/installments`, `.../credit-history`, `.../cash-flow` |
| Admin applications | `GET /api/admin/applications`, `GET /api/admin/applications/{applicationReference}`, `POST .../approve`, `POST .../decline` |
| Admin finance | `GET /api/admin/transactions`, `GET /api/admin/transactions/{transactionReference}`, `GET /api/admin/internal-accounts`, `GET /api/admin/internal-accounts/{purpose}/{currency}/entries`, `GET /api/admin/money-summary` |
| Admin Audit Log | `GET /api/admin/audit-events` |
| Admin operations | `GET /api/admin/jobs`, `GET /api/admin/jobs/{job}/runs`, `GET /api/admin/outbox`, `GET /api/admin/dead-letters`, `POST /api/admin/dead-letters/retry` |
| Health and build | `GET /actuator/health`, `GET /actuator/health/liveness`, `GET /actuator/health/readiness`, `GET /actuator/info` (Admins only) |

Protected endpoints require a session cookie or a bearer token; see [Authentication](docs/authentication.md#authentication). Money-movement, debit card issuance, credit card replacement, card payment, card capture, card refund, credit card repayment, payout, and closing requests, Applications, loan repayments, and loan payoffs require an `Idempotency-Key` header. Keys are kept for at least 24 hours (`idempotency.retention`) and cleaned up daily; replaying a key after it has been deleted runs as a new request. Cross-currency deposits, withdrawals, transfers, and credit card repayments, payouts, and closings can reference an FX rate lock, which can be used once and expires after five minutes. An amount that converts to less than 0.01 in the other currency, in any of these or in a card payment, capture or refund, is rejected with `400 Bad Request` (`Amount too small`); an account closing reports it as an invalid closing.

List endpoints are paginated with `page` and `size`. A `size` above 100 is capped at 100.

`503 Service Unavailable` means try again later. When the same `Idempotency-Key` is still being processed, another payment on the same card is being processed, or a database conflict outlasted the retries, it comes with `Retry-After: 1`; send the same request again with the same key. When the FX rate provider can't give current rates, it comes without the header.

Every row in a transaction list includes the `transactionReference` of the movement it belongs to. `GET /api/transactions/{transactionReference}` opens its detail, and merchants use it as the `purchaseReference` when refunding. Refund rows, on both the cardholder's and the merchant's side, carry the `purchaseReference` of the purchase they reverse.

## How it works

Each area's rules, with worked examples:

- [Authentication](docs/authentication.md): signup, sessions and tokens, lockouts, rate limits, password changes and resets
- [Accounts and money movement](docs/accounts-and-transfers.md): accounts, freezing and closing, deposits, withdrawals, transfers, FX rate locks
- [Cards](docs/cards.md): card lifecycle, payments with capture and release, spending limits
- [Applications](docs/applications.md): applying for credit and how Admins decide
- [Credit cards](docs/credit-cards.md): limits, repayments, statements, interest, late fees, closing a credit account
- [Loans](docs/loans.md): the repayment schedule, collection, late fees and penalty interest, early payoff
- [Savings interest](docs/savings-interest.md): tiered rates, accrual, and payment
- [Transaction history and detail](docs/transactions.md)
- [Notifications and Inbox](docs/notifications.md): what notifies, what stays silent, reminder timing, and how each Notification opens
- [Audit Log and admin area](docs/audit-and-admin.md)
- [Glossary](GLOSSARY.md): the domain terms

## Known limitations

- No real payment network: card refunds and captures work only for merchants inside NeoBank, and payments to outside merchants are captured at once.
- No automatic credit policy or scoring: an Admin decides every Application by hand.
- Admins can decide Applications but can't otherwise change anything for a customer, and all Admins see everything.
- Bearer tokens can't be revoked or refreshed; they expire after 15 minutes.
- Refunds are full refunds only, and an authorization is captured once.
- Kafka runs as a single node without replication, and dead letters can only be retried all together.
- No push notifications or notification mute settings, and an email isn't tracked as delivered.

The full list is in [docs/limitations.md](docs/limitations.md).

## Tests

```bash
bash mvnw test
```

- Unit tests for the domain rules: ledger bounds, statements, schedules, interest, outcomes.
- Controller tests with MockMvc for validation and error responses.
- Integration tests against real PostgreSQL, Redis, Mailpit, and Kafka through Testcontainers: money movement, cards, statements, loans, savings, Applications, the outbox and consumers, sign-in, and the admin views.
- Race tests for the cases that matter: parallel transfers that together overdraw an account, a capture against a release, a payoff against the collection job, an approval against a cancel or a credit account closing.
- Contract tests that pin each event's JSON, and a test that the OpenAPI description renders and documents every area.

PostgreSQL, Redis, and Mailpit start once per test run and are shared by every Spring test context: each context gets its own empty database, and Redis is emptied before every test. Kafka starts once per context. GitHub Actions runs `./mvnw -B verify` on every pull request and every push to `main`.
