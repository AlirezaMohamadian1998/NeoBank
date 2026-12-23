# Architecture

NeoBank is a Spring Boot monolith organized by feature. The [README](../README.md#architecture) has a diagram of the whole system.

## Ledger

- Operation-specific services coordinate deposits, withdrawals, transfers, card payments, captures and releases, card refunds, credit card repayments and payouts, and credit account closings.
- `LedgerPostingService` is the central boundary for balance changes and ledger-entry creation.
- A `BankTransaction` groups its ledger entries and can complete only when debits equal credits in every currency.
- Internal settlement accounts provide the bank side of deposits, withdrawals, and external card purchases.
- Internal accounts (settlement, FX clearing, income, and expense) are append-only inside a posting (see [ADR 0012](adr/0012-append-only-internal-accounts.md)). `LedgerPostingService.postInternal` writes the entry with no balance after it, doesn't touch the account row, and records an `InternalEntryPosted` event in the outbox in the same transaction. A Kafka consumer applies each entry once to the account's projected balance, which can lag behind the entries for a moment. Customer accounts keep their balance and bounds checked inside the posting.
- Every ledger account has an optional minimum and maximum balance. The minimum is enforced on every posting and by a database check; a current account and a loan have a minimum of 0. Internal accounts have no bounds, because their balance is projected after the posting and nothing could check one in time. The maximum is a spending limit: only customer spending is checked against it, so bank charges such as interest and late fees can go over it.
- A hold is a reserved amount on the ledger account (`held_amount`), not a posting. What a ledger account can still spend leaves holds out, a debit can't use held money, and a ledger account with holds can't be closed. Money coming in, such as a credit card repayment, ignores holds.
- A refund is a new transaction with its own ledger entries; the original purchase keeps its entries and only moves from `COMPLETED` to `REFUNDED`.
- Every transaction list is a page of ledger entries mapped to the same row types, so a purchase, refund, or repayment looks the same whichever list it appears in. Card details and authorization times for purchase and refund rows, and the loan and installment for loan rows, are loaded with one query per page for each.

## FX

- A cross-currency transaction posts four entries. The customer side is posted as before, one entry in each currency, and `LedgerPostingService.postFxClearing` then offsets each currency against the internal FX clearing account in that currency. A EUR to USD transfer of 100 EUR at 1.08 debits the source 100 EUR and credits the FX clearing account 100 EUR, then debits the FX clearing account 108 USD and credits the target 108 USD.

  ```mermaid
  flowchart LR
      source[Customer's EUR account] -->|100 EUR| eur[FX clearing EUR]
      eur -.->|rate 1.08| usd[FX clearing USD]
      usd -->|108 USD| target[Customer's USD account]
  ```

  Each solid arrow is one debit and one credit in the same currency. Nothing is posted for the dotted one: it only shows where the rate applies.

- FX clearing accounts are `LIABILITY` ledger accounts with no minimum, so a clearing balance shows the bank's open position in that currency: positive when the bank took in more of it than it paid out, negative when it paid out more. Customer views and statements never show clearing entries.
- Cross-currency transactions store an FX snapshot of the rates used.
- A used FX rate lock is recorded with the transaction's FX snapshot, and a unique constraint on the lock ID lets each lock price only one transaction, even when two requests use it at once.
- FX provider responses are validated, cached with Caffeine, and normalized to the requested base currency. If the provider publishes its hourly rates late, rates up to two hours old are still served, and the provider is asked again at most once a minute. After three failed calls in a row a circuit breaker stops calling the provider for 30 seconds (`fx.provider.circuit-breaker`), so requests that need new rates get their `503` at once instead of waiting for a timeout. Then one trial call decides whether to resume or pause again. Expired rates are never used as a fallback.
- FX rate locks and payoff quotes are kept in Redis as JSON, so every application instance sees them and they survive an application restart. Locks are keyed by customer and lock ID and expire after the lock duration. Quotes are keyed by customer, credit account (or loan), and quote ID, and each expires at its own `expiresAt`; a quote that has already expired is not stored.

## Current and savings accounts

- A current or savings account has no status column: its status (`ACTIVE`, `FROZEN`, or `CLOSED`) is its ledger account's. A frozen ledger account rejects debits and new holds but still takes credits. Capturing a hold placed before the freeze still goes through, because the capture debits the money the hold reserved and releases that hold in one step.
- Closing a current or savings account locks it and its payout account in id order, so two closings paying out to each other can't deadlock, and the payout account can't close in between.
- Savings interest rates live in a table of rate schedules, one per currency and effective date, each with its minimum balance and its tiers. A rate change is a new schedule added by an insert-only Flyway migration; schedules are never edited, deleted, or back-dated.
- Each interest period is a row with its breakdown lines, which keep the schedule and tier they were earned at, so a paid period never changes when rates do. The amount is the sum of the lines; it isn't stored.
- Interest is a `SAVINGS_INTEREST` transaction that debits an internal interest expense account, a new `EXPENSE` ledger type, and credits the savings account. A period that earned 0.00 has a row but no transaction.
- A daily scheduled job pays savings interest. It only picks savings accounts whose last period ended a month ago or earlier, and those never paid. Each account is handled in its own transaction under a pessimistic lock on the account row, and a unique constraint on the account and period start backs it up, so running the job twice never pays twice.

## Cards

- Debit and credit cards share a `Card` base class. Purchases and refunds work on any card through its linked ledger account: a debit card's funding account, or a credit card's credit account.
- One spending check on the ledger account covers every card: how much it can still spend is the balance above the minimum for a current account, and the room below the maximum for a credit account. Going past it is `Insufficient funds` or `Credit limit exceeded`.
- A card authorization is its own row with a status: `AUTHORIZED`, `CAPTURED`, `RELEASED`, or `EXPIRED`. Authorizing places the hold. Capturing releases the whole hold and posts a `CARD_PURCHASE` transaction for the captured amount, so the rest becomes free in the same transaction. The captured amount is read from that purchase, and the held amount is worked out from the authorized amount and the FX rates stored at authorization, which the purchase reuses.
- A scheduled job expires authorizations whose hold period has passed, each in its own transaction under a pessimistic lock, the same lock that capture and release take.
- Card spending limits live on the card, while daily usage is a separate running total per card and day. That total uses `@Version` and the same retries as ledger accounts, so concurrent purchases can't exceed the daily limit.

## Credit accounts

- A credit account owns an `ASSET` ledger account: the bank is owed what the customer spends. Its ledger account has no minimum, which is how a credit balance (a negative balance) is stored, and the credit limit is its maximum.
- A credit limit is the credit account ledger's maximum balance. An Admin raising it and the customer lowering it both change that row, so a card payment checked against the old limit fails its version check and is retried against the new one.
- A daily scheduled job writes Credit Statements and charges late fees. Each credit account is handled in its own transaction under a pessimistic row lock, and a unique constraint on the account and statement date backs it up, so several application instances can run the job at once without creating a statement twice. An account that hits a version conflict is retried on its own, and one that still fails is logged and picked up by the next run.
- Interest is a `CREDIT_CARD_INTEREST` transaction that debits the credit account and credits an internal interest income account, a new `INCOME` ledger type.
- A late fee is a `CREDIT_CARD_LATE_FEE` transaction that debits the credit account and credits an internal fee income account, also `INCOME`. It is linked to the statement it was charged for, and a statement can hold only one link, so running the job again never charges twice.
- A credit account is closed when its ledger account is closed; there is no separate status. Closing also records `closed_at` on the ledger account and closes every card on the credit account that isn't already closed. A closed ledger account rejects every posting.
- A close takes a pessimistic lock on the credit account as the first query of its transaction, so two closes of the same credit account run one after the other and the second sees the first one's result.

## Loans

- A loan owns an `ASSET` ledger account that holds the outstanding principal. The payout is a `LOAN_DISBURSEMENT` transaction that debits it and credits the customer's account.
- A loan's repayment schedule is fixed when it is paid out and stored as one row per installment (see [ADR 0001](adr/0001-fixed-loan-repayment-schedule.md)). An installment's status is derived from its due date and whether it was paid, and a loan is paid off when its ledger account is closed; neither has a status column. Late fees and penalty interest aren't stored either: what's owed is worked out from the date, and what was paid is the linked transaction.
- Collecting an installment moves its charges onto the loan first, each a transaction that debits the loan and credits an income account: `LOAN_INTEREST` and `LOAN_PENALTY_INTEREST` to interest income, `LOAN_LATE_FEE` to fee income. Then one `LOAN_REPAYMENT` takes the installment plus its late fee and penalty interest from the repayment account. The customer sees one line per installment, and interest and fees become income only when they are collected.
- A payoff works the same way with one `LOAN_PAYOFF` transaction for the whole quoted amount, so the customer sees one line. The charges of the installments it settles are linked to those installments, which is how the installment list can still show what each one was charged.
- A daily scheduled job collects due installments. Each loan is handled in its own transaction under a pessimistic lock on the loan row, which the pay button and the payoff take too, so they can't collect the same installment twice.
- Approving a Loan Application and changing a loan's repayment account read the account with a shared lock, and closing looks for loans repaying from the account with a locking read, so a loan can't start repaying from an account that is closing at the same moment.

## Applications

- Applications are one table per kind under a shared `applications` table (JPA `JOINED` inheritance). The stored status is `PENDING`, `APPROVED`, `DECLINED`, or `CANCELLED`; `EXPIRED` isn't stored, it's a `PENDING` one whose `expires_at` has passed, so no job has to expire them. `expires_at` is fixed when applying, so a later change to `application.validity` doesn't move it.
- Submitting locks the customer row (the credit account for a Credit Limit Increase) and then checks for a pending, unexpired Application of the same kind, so parallel submissions can't both pass. There's no unique index for it: expired Applications keep `PENDING` in the column, and such an index would stop the customer from applying again.
- Approve, decline, and cancel lock the Application row and need it pending and unexpired, so an Admin's decision and the customer's cancel can't both happen. A Credit Limit Increase's approval then locks the credit account, and closing the credit account locks the account first and the Application after, so the two can deadlock. PostgreSQL ends one of them, and its `@Retryable` runs it again against the new state.

## Events and Kafka

- Events go into an `outbox_events` table in the same transaction as the change they describe, so an event exists exactly when its change committed. A publisher polls the table every 500 ms under a ShedLock lock, so one instance publishes at a time, in insert order: it takes up to 500 unpublished rows (`outbox.publish-batch-size`), sends each to Kafka keyed by its aggregate id, waits for the broker's acknowledgement, and marks them published. A crash after sending and before marking sends them again, so every consumer expects duplicates. When a send fails, the publisher logs one warning, marks nothing in the batch as published, and sends the whole batch again on the next run. A daily job at 02:15 UTC deletes published rows older than 7 days (`outbox.retention`, `outbox.cleanup-cron`).

  ```mermaid
  flowchart LR
      change[A change,<br/>such as a transfer] -->|same transaction| outbox[(outbox_events)]
      outbox -->|publisher, every 500 ms| topic[[Kafka topic]]
      topic --> email[Email consumer]
      topic --> inbox[Inbox consumer]
      topic --> projection[Internal account<br/>projection]
      email & inbox & projection -->|still failing after 3 retries| dlt[[Dead-letter topic]]
      dlt -->|an Admin retries| topic
  ```

  Each consumer reads only the topics it needs, and each topic has its own dead-letter topic.

- There is one topic per aggregate type: `neobank.internal-account` (3 partitions, keyed by the internal account's ledger reference), `neobank.transfer`, `neobank.loan`, `neobank.customer`, `neobank.application`, `neobank.transaction`, `neobank.card-authorization` (keyed by authorization reference), and `neobank.credit-account` (keyed by account number), with 1 partition each. Topics keep events for 7 days. Customer events are keyed by a SHA-256 hash of the email, so one address's events stay in order without the address appearing in Kafka keys.
- Events are versioned JSON, with `event-id`, `event-type`, and `event-version` headers. Most events carry everything their consumer needs, such as the recipient's email; `TransactionCompleted` and the Payment Reminder events (`StatementPaymentReminder`, `InstallmentDueSoon`) carry only identifiers, and their consumer reloads the current state. Reminders are also checked against the consumer's clock, so one delivered late says what's true now, or is dropped when paid or past due. A fixture per event version pins its JSON: adding a field keeps the version, while renaming or removing one needs a new version that consumers accept alongside the old one.
- The projection and email consumers record the event ids they have handled in their own tables, in the same transaction as their work, and skip an id they have seen. The projection keeps its rows for good; the email consumer keeps them for 30 days, deleted by a daily job at 02:45 UTC, so that they outlive every dead letter and a retry never sends an email twice. The inbox consumer keeps no processed-events table: a unique key on `(customer_id, kind, target_reference, due_date)` with `NULLS NOT DISTINCT` makes a redelivered event write nothing. The projection and inbox consumers handle up to 500 events in one transaction, because a commit per event is what limited them. If one event fails, that transaction is rolled back and the events are handled one by one, so only the failing one is retried. The email consumer handles one event at a time, because an email can't be rolled back. A failing event is retried after 1, 2, and 4 seconds, then moved to the topic's `-dlt` dead-letter topic, which keeps it for 14 days; unknown event types and unknown event versions are dead-lettered without retries.
- Only `InboxConsumer` writes Notifications. Every Notification starts as an outbox event, including those from jobs (hold expiry, statements, reminders). `NotificationConsumer` listens on `neobank.loan` too and ignores `InstallmentDueSoon` on purpose so it isn't dead-lettered.
- The email consumer (`NotificationConsumer`) sends every customer email. A signup or password-reset request only records its event; the consumer then checks whether the email is a customer, applies the mail cooldown, creates the link token, and sends the email. The email is sent before the handled event commits, so a crash between the two sends it twice rather than never.
- At this project's traffic, a pessimistic lock on each internal account row would also have stopped the conflicts. Kafka and the outbox are here mainly to show the pattern; ADR 0012 has the trade-off. The publisher polls the table; Debezium reading PostgreSQL's write-ahead log is the upgrade path, and the outbox columns already follow its Outbox Event Router names.

## Scheduled jobs

Every job except the hold expiry runs once a day. Times are UTC, and each one can be changed with its setting.

| Time | Job | What it does | Setting |
|---|---|---|---|
| every 10 minutes | `CARD_AUTHORIZATION_EXPIRY` | Expires card authorizations not captured within 7 days | `card-authorizations.cron` |
| 00:15 | `CREDIT_STATEMENTS` | Writes Credit Statements and charges late fees | `credit-statements.cron` |
| 00:20 | `PAYMENT_REMINDERS` | Sends Payment Reminders | `payment-reminders.cron` |
| 00:30 | `LOAN_COLLECTIONS` | Collects due installments | `loan-collections.cron` |
| 01:00 | `SAVINGS_INTEREST` | Pays savings interest | `savings-interest.cron` |
| 02:00 | `IDEMPOTENCY_CLEANUP` | Deletes idempotency records older than 24 hours | `idempotency.cleanup-cron` |
| 02:15 | `OUTBOX_CLEANUP` | Deletes published events older than 7 days | `outbox.cleanup-cron` |
| 02:30 | `NOTIFICATION_CLEANUP` | Deletes Notifications older than 90 days | `inbox.cleanup-cron` |
| 02:45 | `PROCESSED_NOTIFICATION_EVENT_CLEANUP` | Deletes the email consumer's handled event ids older than 30 days | `notification.cleanup-cron` |
| 03:00 | `JOB_RUN_CLEANUP` | Deletes job runs older than 90 days | `job-runs.cleanup-cron` |
| 03:30 | `RECONCILIATION` | Checks every balance and transaction | `reconciliation.cron` |

- With several application instances, each scheduled run of a job takes a lock in Redis (ShedLock), so only one instance runs it; the others skip that run. A lock is held for at least a minute, so instances whose clocks differ slightly don't run a fast job twice, and for at most 30 minutes, so a crashed run's lock expires. The startup catch-up run takes no lock and runs on every instance, so a lock left by a crashed run never stops a restarted instance from catching up. The row locks and unique constraints above keep that duplicate work from posting anything twice.
- The Payment Reminder job records each reminder in its own transaction, so one that fails is skipped without stopping the others. It runs daily at 00:20 UTC (`payment-reminders.cron`), and the Notification cleanup job runs daily at 02:30 UTC and deletes rows older than 90 days (`inbox.retention`, `inbox.cleanup-cron`), both locked with ShedLock and catching up on startup.
- A nightly job at 03:30 UTC (`reconciliation.cron`) checks every ledger account's stored balance against the sum of its applied entries, that every transaction's debits equal its credits in each currency, and that no internal entry has waited more than a day to be applied to its account's projected balance, for example because its event was dead-lettered. Mismatches are logged at `ERROR` and counted as failed items of the job run, so the Admins get an email. It checks everything each night rather than only what changed since the last run: at this project's size a full check is cheap, and it can't miss anything when the job skips a night.

## Across features

- Idempotency records store a hash of a canonical request and a reference to the original result, so retries replay instead of repeating. A scheduled job runs every day at 02:00 UTC and deletes records older than the configured retention (24h by default, `idempotency.retention`, `idempotency.cleanup-cron`), and also runs at startup to catch up.
- Ledger accounts use `@Version`, and conflicting writes are retried with Spring's `@Retryable`. Deposits and withdrawals also lock the ledger account first, so parallel ones on the same account wait instead of conflicting.
- Audit timestamps come from the application's `Clock` bean, so tests can move time.
- Each customer's password version is a column on the customer row. A password change or reset raises it with one atomic `UPDATE`, in the same transaction as the new password. It isn't mapped on the entity, so saving a customer can never write an old version back.

## Operations

- **Health.** `/actuator/health/readiness` checks PostgreSQL and Redis, which every request needs. Kafka isn't part of it, because the outbox keeps events while Kafka is down. `/actuator/health/liveness` checks no dependency, so a database outage doesn't look like an app that needs a restart. Both are public and show only a status; Admins also see each dependency. `/actuator/health` itself includes Kafka and returns `503` while Kafka is down, so the hosting platform must check the readiness path instead, or a Kafka outage would restart the app. There is no mail check, because production sends over Brevo's HTTP API.
- **Job runs.** Every run of a scheduled job, startup catch-ups included, is a row in `job_runs` with its start, end, failed items, and error. Its outcome is worked out from those when it's read: `RUNNING`, `SUCCEEDED`, `COMPLETED_WITH_FAILURES` (some items were skipped), `FAILED` (the run stopped with an error), or `INTERRUPTED` (no end after 30 minutes). An ordinary Failed Collection isn't a failed item. A job is overdue when its next scheduled time after its last run passed more than 15 minutes ago. An error in a startup catch-up is stored and logged and doesn't stop the app from starting. The outbox publisher isn't recorded, because it runs every 500 ms. A daily job at 03:00 UTC deletes runs older than 90 days (`job-runs.retention`, `job-runs.cleanup-cron`).
- **Job emails.** A `FAILED` or `COMPLETED_WITH_FAILURES` run is emailed to every Admin, unless the same job had another one in the 12 hours before. The email is sent directly, not through the outbox, so a Kafka problem can't hold it back. If sending fails, it's logged and not tried again.
- **Dead letters.** The waiting count of a dead-letter topic is its end offset minus its first offset. A retry reads every dead letter up to the end offsets it saw at the start, sends each event once to its original topic with the same key and `event-id`, waits for Kafka to acknowledge all of them, and then deletes them from the dead-letter topics. If it fails before the delete, they are sent again on the next retry, and the consumers skip what they have already handled. An event that fails again becomes a new dead letter.
- **Build.** `/actuator/info` shows Admins the version, the build time, and the git commit, which comes from Render's `RENDER_GIT_COMMIT` variable (`unknown` elsewhere).
- **Client IP.** The rate limits and the Audit Log use the address the trusted proxy forwarded. Tomcat reads `X-Forwarded-For` from the right, only when the connection comes from a private address, and takes the first address that isn't private. An address the client writes into the header itself is ignored. The web app's requests come through Vercel and then a public proxy in front of Render, so Tomcat would see that proxy. Vercel therefore adds a secret header (`X-Proxy-Secret`), and when it matches `PROXY_SECRET`, `ClientIpFilter` uses the first address in `X-Forwarded-For`, which Vercel sets to the visitor's.
- **Requests in the log.** Every response has an `X-Request-Id`, and every log line written while handling the request shows it. A caller can send its own id of up to 64 letters, digits, and dashes. Each request also logs its method, path, status, and duration, without the query string, which can hold emails. Health probes aren't logged.
- **Time limits.** Redis commands wait 2 seconds and a free database connection 5 seconds. A Kafka send waits 5 seconds for a broker it can't reach and 30 seconds for an acknowledgement.
- **Shutdown.** Requests in progress get up to 10 seconds to finish, then running jobs up to 15, inside the 30 seconds Render allows by default. A job cut off anyway catches up on the next start.
- **Memory.** The app needs over 300 MB besides the Java heap, so in a 512 MB container the JVM's default heap (a quarter of the memory) is as high as it can go: at 40% the container was killed once the heap filled up.

## What we left out

This section covers what NeoBank would need before it handled real money or real traffic, and what would make us add it. It runs as one instance with one Kafka node, nothing outside the app watches it, and restoring a backup has never been tested. The [known limitations](limitations.md) list the gaps in what it does for customers. Splitting it into services is its own decision, in [ADR 0015](adr/0015-one-application-instead-of-microservices.md).

### Running in production

- **Several instances behind a load balancer.** Needed when one instance can't carry the load, or when a restart may no longer interrupt customers. The app is ready for it: sessions, rate limits, FX rate locks, and job locks are in Redis, and only the FX provider's rates are cached per instance.
- **Rolling deploys.** Replacing instances one at a time comes with having several. The old and new version then run against the same database for a moment, so a migration that renames or drops a column would have to be split over two releases.
- **Kubernetes.** Worth its upkeep once there are several services to run, or when the hosting platform can't do rolling deploys and autoscaling. The readiness and liveness checks and the shutdown time limits it needs already exist.
- **Backups.** The targets for real money would be to lose at most 5 minutes of data (RPO) and be running again within an hour (RTO). That takes continuous archiving of PostgreSQL's write-ahead log, so the database can be restored to any point in time, and regular restore drills. Restoring PostgreSQL alone isn't enough here: Kafka's consumers would already be past events whose effects the restored database has lost. Events published shortly before the restore point would have to be sent again from the outbox, and consumers skip those they have handled. If one is missed, reconciliation reports the internal entry it belonged to a day later.
- **Replicated Kafka.** Three brokers instead of one, before any real money. Today losing the broker's disk loses the events not yet consumed.
- **A secret store.** Secrets are environment variables, and changing one means a redeploy. With real money they would live in a store that controls and records who reads them and can replace them on a schedule.
- **Debezium instead of the polling publisher.** The publisher sends up to 500 events and then pauses for 500 ms, so it stays under 1,000 events per second; the [load test](load-test.md) measured about 830. Debezium comes when that isn't enough or the delay matters ([ADR 0012](adr/0012-append-only-internal-accounts.md)).
- **A read replica.** For Admin searches, money summaries, and long transaction histories, once they slow down customer requests. A replica lags slightly behind, so anything that checks a balance before moving money stays on the primary.
- **Partitioning ledger entries by date.** Reconciliation reads every entry each night, and its lock lasts 30 minutes. When a run gets close to that, entries would be partitioned by month and old months checked once and closed.
- **A schema registry.** Producer and consumers are the same application today, and a test pins each event's JSON. A registry that rejects incompatible event changes is worth it once another team's service reads the events.

### Observability

Today there are log lines with a request id, health checks, and the Admins' operations view. The usual stack would be at least three more services to host, for an app that runs as one instance.

- **Metrics** are numbers recorded over time, such as requests per second. Prometheus collects them and Grafana draws them. Here the useful ones are response times, `503` responses, retries after version conflicts, the age of the oldest unpublished event, waiting dead letters, and how long each job takes.
- **Logs** from every instance would go to one searchable place, such as Loki, also viewed in Grafana. With one instance the hosting platform's log view is enough. With several, one search for a request id would find its lines wherever they were written.
- **Tracing** follows one operation through every part it passes and shows how long each took. OpenTelemetry is the standard for recording it. A transfer goes through the request, the outbox, Kafka, and the email consumer, but the request id stops at the outbox. The trace id would have to be stored with the outbox event and sent as a Kafka header, so that the email shows up in the same trace as the transfer.

Five alerts would come first, because each means customers are affected or soon will be:

| Alert | What it means |
|---|---|
| The readiness check fails, seen from outside the app | Customers can't use the bank |
| The oldest unpublished event is older than 5 minutes | Emails, Notifications, and internal balances have stopped |
| Any dead letter is waiting | An event failed all its retries and is deleted after 14 days |
| A job is overdue or interrupted | Statements, collections, or interest are late |
| `503` responses after exhausted retries go up | Requests conflict more than the retries can absorb |

Job runs that fail or skip items already email the Admins.
