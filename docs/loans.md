# Loans

A loan is a fixed amount paid out once and paid back in equal monthly installments over a fixed term at a fixed annual rate. Credit cards cover revolving credit; loans don't.

## Applying

- `GET /api/loans/terms` shows, before applying, the term range, the late fee grace days and penalty margin, and for each currency the principal range, late fee, and rate bands.
- `GET /api/loans/preview` with a `currency`, `principal`, and `termMonths` shows what that loan would cost: the rate, the regular and last installment, the total interest, and the total repaid. It runs the same calculation and limit checks as applying, so a loan taken with the same values gets exactly these amounts, and it saves nothing. Values outside the limits are rejected with `400 Bad Request`, with the same messages as an application.
- `POST /api/loan-applications` with a `principal`, a `termMonths`, a `disbursementAccountNumber`, and a `repaymentAccountNumber` submits a Loan Application (see [Applications](applications.md#applications)). The rate is fixed when applying. Once an Admin approves it, the loan is paid out at once and its schedule starts on the day of the approval.
- Both accounts must be the customer's own open, unfrozen current accounts in the same currency, which becomes the loan's currency. They can be the same account. There is no FX on loans; a customer with money in another currency transfers it first.
- The principal must be within the currency's limits (`loan.currencies.<CCY>.min-principal` / `max-principal`, for example 500 to 50,000 USD) and the term between 6 and 60 months (`loan.min-term-months` / `max-term-months`). Otherwise the application is rejected with `400 Bad Request`.
- The annual rate depends on the currency and the term, from `loan.currencies.<CCY>.rate-bands`: the first band whose `max-term-months` covers the term. For USD, EUR, and GBP: up to 12 months 9.99%, up to 36 months 12.99%, up to 60 months 14.99%. The rate is fixed for the life of the loan.
- There is no limit on active loans and no automatic check of overdue installments: the Admin decides with the customer's Credit History in front of them (see [ADR 0014](adr/0014-admins-decide-applications-without-credit-policy-checks.md)).

## Repayment schedule

- The whole schedule is fixed at payout. Each installment has a due date and a principal and interest part, and the schedule never changes afterwards. Paying late adds a late fee and penalty interest on top of the installment, but doesn't change it; paying ahead doesn't reduce its interest. See [ADR 0001](adr/0001-fixed-loan-repayment-schedule.md).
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

## Collection and statuses

- A job runs every day at 00:30 UTC (`loan-collections.cron`) and takes every installment that is due today or earlier from the repayment account, oldest first, each together with its late fee and penalty interest. It takes whole installments only and stops at the first one the account can't cover. A frozen repayment account pays nothing, so its installments are missed. If the job missed days, it catches up in one run. It also runs once when the application starts, so installments missed while the application was down are collected as soon as it is back.
- An installment is `SCHEDULED` before its due date, `DUE` on its due date while unpaid, `OVERDUE` from the next day while unpaid, and `PAID` once collected. The status comes from the date, so an installment shows `DUE` from midnight until the job runs.

  ```mermaid
  stateDiagram-v2
      [*] --> SCHEDULED: loan paid out
      SCHEDULED --> DUE: due date comes
      DUE --> OVERDUE: still unpaid the next day
      SCHEDULED --> PAID: paid ahead or loan paid off
      DUE --> PAID: collected
      OVERDUE --> PAID: collected with penalty interest, plus a late fee after 5 days
  ```

- After the last installment is collected, the loan is `PAID_OFF`.
- A failed collection gives no error, since there's no request to answer: the installment simply stays unpaid and becomes overdue. Customers see it in the loan's `overdue` flag and the schedule, and get one "Collection failed" email per installment, at its first failed collection, with the reason (not enough money or a frozen account) and the total now needed. An installment the run stops before counts as failed too.

## Late fee and penalty interest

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

## Paying manually

- `POST /api/loans/{loanReference}/repayments` with a `scope` collects right away instead of waiting for the job:
  - `DUE_AND_OVERDUE` pays every installment that is due or overdue.
  - `DUE_OVERDUE_AND_CURRENT` also pays the current period's installment, the next one due, ahead of time. Only one period can be paid ahead; to pay more, pay the loan off.
- There is no amount: the bank adds up what the scope covers, including late fees and penalty interest. It's all or nothing. If the repayment account can't cover the total, nothing is paid and the request is rejected with `409 Conflict`. Nothing to pay, or a paid-off loan, is rejected with `409 Conflict` too.
- A prepaid installment is skipped by the job on its due date. The schedule and its interest don't change.
- The loan shows what each scope would take today, in `dueAndOverdueAmount` and `dueOverdueAndCurrentAmount`, worked out the same way as the repayment. Penalty interest grows daily, so the amounts can rise the next day. They are 0 when there is nothing to pay, and on a paid-off loan.
- Repeating a request with the same `Idempotency-Key` returns the loan's current state without paying again.

## Paying off early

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

## Viewing and changing a loan

- `GET /api/loans` lists the customer's loans, newest first, with the `installmentAmount`, `outstandingPrincipal`, the `nextDueDate` and `nextInstallmentAmount` (the oldest unpaid installment), and an `overdue` flag.
- `GET /api/loans/{loanReference}` adds the payout and repayment account numbers. `GET /api/loans/{loanReference}/installments` returns the schedule with each installment's status, `lateFee`, and `penaltyInterest` (owed so far while unpaid, charged once paid), 12 per page by default, in order. A paid installment shows `paidOn`, the day of its collection, repayment, or payoff. `daysLate` is 0 when it was paid on or before its due date, the days between otherwise, or the days so far while it's unpaid past due; it's left out while the installment is unpaid and not past due. A paid installment carries the `repaymentTransactionReference` of the `LOAN_REPAYMENT` that paid it, which opens with `GET /api/transactions/{transactionReference}`; it's null for installments settled by a payoff.
- `PUT /api/loans/{loanReference}/repayment-account` with an `accountNumber` moves collection to another of the customer's current accounts in the loan's currency, from the next collection on. It's rejected with `400 Bad Request` for another kind of account or currency and with `409 Conflict` for a paid-off loan. The payout account never changes.
- Another customer's loan gives `404 Not Found`.
- In account history, the payout shows as `LOAN_DISBURSEMENT`, each collected installment as one `LOAN_REPAYMENT` with its `installmentNumber` (its late fee and penalty interest included), and a payoff as one `LOAN_PAYOFF`. Their details add the `loanReference`, the installment of a repayment, and the breakdown of a payoff (see [Transaction detail](transactions.md#transaction-detail)).
