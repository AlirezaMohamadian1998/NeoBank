# One application instead of microservices

NeoBank is one Spring Boot application with one PostgreSQL database, organized by feature. We chose this over
microservices because a money movement and everything that belongs to it commit in one database transaction: the
ledger entries, the balance check, the idempotency record, and the outbox event all exist, or none of them do. One
developer and one deployment also gain nothing from services that are released and scaled separately.

This isn't a strictly modular monolith. Many feature packages import each other, such as `account` and `loan`, and
nothing enforces boundaries between them. A split would start by removing those cycles inside the one application.

## When we would split

Neither of these is true today:

- A second team needs to release its part on its own schedule.
- The load or the failures of one part affect banking requests, such as slow email sending.

## Where we would cut

One service at a time, from the least to the most risk to money:

| # | Service | Packages | What has to change first |
|---|---|---|---|
| 1 | Email | `notification`, `mail` | Little: it already works from events. Creating signup and reset links moves to Identity |
| 2 | Audit Log | `audit` | Audit Events are written in the transaction of the change. They would go through the outbox: a little late, but not lost |
| 3 | Inbox | `inbox` | It reloads accounts, loans, statements, and transactions from their tables. Its events would have to carry that data |
| 4 | Identity | `auth`, `customer`, Admin sign-in | Other tables have foreign keys to `customers`. They would keep only a customer reference |
| 5 | Loans | `loan`, Loan Applications | Disbursements, collections, and payoffs post to the ledger directly. They would become sagas |
| 6 | Cards | `card`, `creditaccount`, Credit Card Applications, Credit Limit Increases | The same for payments, refunds, repayments, interest, and fees |
| – | Core ledger | `ledger`, `transaction`, `account`, `internalaccount`, `savings`, `fx`, `reconciliation` | Stays whole |

- **The core ledger is never split further.** The debits and credits of a posting must commit together. Deposits,
  withdrawals, and transfers therefore stay one database transaction.
- **FX stays in the core ledger.** It is one outside API with a cache, and a rate lock is marked as used in the same
  transaction as the money movement it prices.
- **Credit accounts go with cards, not with loans.** Both are credit, but `loan` and `creditaccount` don't use each
  other at all, while approving a Credit Card Application opens the credit account and issues its card in one step.
- **Debit cards go with cards, not with accounts.** They share their lifecycle, payments, holds, and limits with credit
  cards. The current account is only where the money comes from, so Cards would keep its account number.
- **Admin views, Credit History, and cash flow own no data.** They would ask the services, or read a copy built from
  events.

Each service would have its own database. A gateway in front would check the sign-in once and route requests, and calls
between services would carry an idempotency key, so a repeated call never moves money twice.

## What a split would cost

A database can't roll back work that another service has already committed. An operation across services becomes a
saga: several small transactions, with a compensating step that undoes the earlier ones when a later one fails.

Approving a Loan Application is one transaction today. As a saga it would be:

1. Loans marks the Application as approved, with the disbursement pending.
2. The core ledger posts the disbursement, with an idempotency key.
3. Loans activates the loan. If the ledger refused because the account is frozen or closed, Loans declines the
   Application instead.

Between the steps a loan can be approved but not disbursed, a state that can't exist today. Card payments fit better,
because an authorization is already a reservation that can be released (see
[ADR 0007](0007-card-authorization-as-a-hold.md)).

Closing a current account would be the hardest. Today one transaction checks its loans, pending Applications, debit
cards, and holds. After a split the core ledger would have to ask Loans and Cards, and an answer could be outdated by
the time the account closes. The account would first need a "closing" state that refuses new uses.
