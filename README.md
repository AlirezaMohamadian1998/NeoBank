# NeoBank

NeoBank is a banking backend: accounts, cards, loans, and savings on top of a double-entry ledger, built with Java 21 and Spring Boot 4 as a personal portfolio project. It is about moving money correctly when requests run in parallel, get repeated, or fail halfway, rather than about connecting to real payment networks.

In a [load test](docs/load-test.md) on one laptop, 50 clients made about 600 deposits per second, all posting to the same settlement account, with no failures and 95% answered within 111 ms. The page also shows the two weak spots the test found and how they were fixed.

**[Try the live demo](https://neobank-web-three.vercel.app).** It runs on free hosting and sleeps when nobody uses it, so the first load can take a while (usually 2-3 minutes). It is not a real bank, so please don't enter real personal details beyond an email address for signing up.

The companion React + TypeScript frontend lives in [NeoBank-Web](https://github.com/AlirezaMohamadian1998/NeoBank-Web).

## Screenshots

The [web app](https://github.com/AlirezaMohamadian1998/NeoBank-Web) on this backend, with demo data.

| | |
| --- | --- |
| ![Overview: balances per currency, accounts and recent activity](docs/images/overview.png) | ![Credit account: amount owed, available credit and monthly statements](docs/images/credit-account.png) |
| ![Loan: outstanding principal and the installment schedule](docs/images/loan.png) | ![Admin: an application with the customer's credit history and cash flow](docs/images/application-review.png) |

## What it does

- **Accounts.** Current and savings accounts in four currencies, with deposits, withdrawals, transfers, FX rate locks, freezing, and closing. Savings earn tiered interest.
- **Cards.** Debit and credit cards with authorization, capture, release, refunds, and spending limits.
- **Credit.** Monthly statements with interest, a grace period, minimum payments, and late fees.
- **Loans.** Fixed installments, automatic collection, penalty interest, and early payoff with a quote.
- **Applications.** Customers apply for loans, credit cards, and higher limits; an Admin decides with their Credit History and cash flow in view.
- **Sign-in.** Email-first signup, sessions for the web app and bearer tokens for API clients, lockouts, rate limits, and an Audit Log.
- **Notifications.** Emails and an in-app Inbox, sent from domain events through an outbox and Kafka.
- **Operations.** Job history, dead letters with a retry, health probes, and a nightly reconciliation of the whole ledger.

The [full feature list](docs/features.md) has the details.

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

The code as a graph, tests included. Each dot is a file, class, method, or field, and each line is a connection such as a call. Drawn with [CBM Lens](https://github.com/DeusData/codebase-memory-mcp), showing 5,000 of about 7,700 nodes.

<img src="docs/images/code-graph.png" alt="Graph of the code: two dense clusters joined by many connections, with small groups around them" width="700">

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

Behind a web app proxy with a public address, such as Vercel, set `PROXY_SECRET` to a long random value and have the proxy send it as `X-Proxy-Secret`. Without it, the rate limits and the Audit Log see the proxy's address instead of the visitor's.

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
- [Load test](docs/load-test.md): parallel deposits, what they showed, and how to repeat it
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
