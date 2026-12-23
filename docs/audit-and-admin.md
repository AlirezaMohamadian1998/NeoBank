# Audit Log and admin area

## Audit Log

- Every sign-in, sign-out and failed sign-in of an existing customer, the start of a Login Lockout, password changes and resets, ended sessions, account freezes, unfreezes and closings, card status and spending limit changes, credit account closings, credit card replacements, credit limit changes, loan repayment account changes, and submitted and cancelled Applications are recorded, with the time, the IP address and the user agent. Sign-ins with unknown emails aren't.
- Changes record what it was before and after in `details`, as `from` and `to`.
- Money movements aren't repeated in the Audit Log; they are in the transactions.
- `GET /api/customers/me/audit-events` gives the customer their own events, newest first. Admins' views of their data aren't shown to them.
- Events are never changed or deleted.

## Admin area

Admins decide Applications, can retry dead letters, and otherwise only read. Every decision is recorded in the Audit Log with the Admin and the customer, and so is every view of the bank's or a customer's data: opening one record is one `RECORD_VIEWED` event with its reference, and a list or search is one `RECORDS_SEARCHED` event with its filters, never one per row. Each event names the customer it was about, if there is one. Looking at the operations view isn't recorded, but a retry is.

- **Customers:** `GET /api/admin/customers?query=` searches by email or name. A customer's profile, deposit accounts, credit accounts, transactions, cards, credit statements and their lines, loans and installments are shown exactly as the customer sees them.
- **Applications:** `GET /api/admin/applications` is the queue, oldest first, `PENDING` only unless `status` says otherwise, filtered by `kind` and `customerReference`. `POST .../{applicationReference}/approve` carries an Application out at once: a Loan Application takes no body, a Credit Card Application needs the `creditLimit`, and a Credit Limit Increase needs the approved `creditLimit`, above the current limit and at most the requested one. A wrong body is `400 Bad Request` and leaves it pending. If an account was frozen or closed since the customer applied, approval declines it on its own instead: still `200 OK`, with `declinedAutomatically: true`. `POST .../decline` needs a `reason` of 1 to 500 characters, which the customer sees. Deciding an Application that is no longer pending or has expired is `409 Conflict`.
- **Credit History:** `GET /api/admin/customers/{customerReference}/credit-history` lists every loan and credit account the customer has had, newest first, with counts of how each was repaid: per loan, the installments paid, late and overdue, the days past due, late fees, and penalty interest charges; per credit account, the limit, what's owed, and how many statements were paid in full, partially paid, missed, or still open.
- **Cash flow:** `GET /api/admin/customers/{customerReference}/cash-flow` gives each deposit account's balance and the money in and out in each of the last 12 calendar months and the current one so far, in UTC and the account's own currency. An account opened later starts at its opening month, so months before it existed don't look like months without income. Transfers between the customer's own deposit accounts are left out, so moving money to savings isn't counted twice.
- **Every transaction:** `GET /api/admin/transactions` lists every transaction in the bank, the bank's own included, filtered by `type`, `status`, `requestedCurrency`, `dateFrom`, `dateTo` and `customerReference`. `GET /api/admin/transactions/{transactionReference}` shows every posting with its account and owner, or the purpose of the bank's own account. Viewing a transfer between two customers records one event for each of them.
- **The bank's own accounts:** `GET /api/admin/internal-accounts` lists each internal account with its projected balance, and `GET /api/admin/internal-accounts/{purpose}/{currency}/entries` its postings, newest first.
- **Money summary:** `GET /api/admin/money-summary?from=&to=` gives, per currency, the money that came in and went out through the settlement accounts, interest income, fee income, interest paid and the net. It is summed from the postings, so it never lags, and lists every currency the bank holds, with zeros when nothing moved.
- **Audit Log:** `GET /api/admin/audit-events` searches every customer's and Admin's events, filtered by `customerReference` (the customer's own events and Admin views about them), `adminEmail`, `eventType`, `dateFrom` and `dateTo`. Its events also show who did each one.

## Operations view

Shows whether the bank's background work is healthy. [Architecture](architecture.md#operations) explains how it works.

- **Jobs:** `GET /api/admin/jobs` lists every scheduled job with its last run, its next scheduled time, and whether it is overdue. `GET /api/admin/jobs/{job}/runs` lists one job's runs, newest first.
- **Outbox:** `GET /api/admin/outbox` gives the number of events waiting to be sent to Kafka and the time of the oldest. One older than a minute or so means events aren't going out. It works while Kafka is down.
- **Dead letters:** `GET /api/admin/dead-letters` counts the events a consumer gave up on, per topic. `POST /api/admin/dead-letters/retry` sends them all back to their consumers; fix the cause first, or they fail again. It is recorded as `DEAD_LETTERS_RETRIED` with the number of events. Both return `503 Service Unavailable` when Kafka doesn't answer.
- **Emails:** every Admin gets an email when a job run fails or skips items, unless the same job had another such run in the 12 hours before. A daily job that keeps failing is emailed every day, and one that runs every 10 minutes only the first time, until it has gone 12 hours without a bad run.
