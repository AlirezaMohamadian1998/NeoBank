# Credit cards

## Credit cards

- `GET /api/credit-cards/terms` shows, before issuing, what a new card gets in each currency: the credit limit, the annual interest rate, the minimum payment floor, and the late fee, plus the minimum payment percent and how many days after a statement its payment is due.
- A credit card is opened through a Credit Card Application (see [Applications](applications.md#applications)). The Admin who approves it sets the credit limit; the bank default for the currency (`credit-account.default-credit-limits`) is shown to them as a suggestion. The card starts `INACTIVE`.
- `PUT /api/credit-accounts/{accountNumber}/credit-limit` with a `creditLimit` lowers the limit at once, without an Admin. It must be below the current limit (`400 Bad Request`) and at least what is owed plus what is on hold (`409 Conflict`). A higher limit needs a Credit Limit Increase.
- `POST /api/credit-cards/{cardReference}/replacement` replaces a `BLOCKED` or `CLOSED` card while its credit account is open. The new card has a new reference, number, and expiry, starts `INACTIVE`, and keeps the old card's spending limits; the old card keeps its status. It's rejected with `409 Conflict` while the credit account has a card that isn't blocked or closed, so a card is replaced once. The statements, transactions, and payoff stay with the credit account.
- The credit account holds the debt, so it carries on when a card is frozen, blocked, or closed. Closing a card doesn't require a zero balance. To close the credit account itself, see [Closing a credit account](#closing-a-credit-account).
- Credit Account responses (`GET /api/credit-accounts`, `GET /api/credit-accounts/{accountNumber}`) include `creditLimit`, `balance` (what the customer owes), `availableCredit` (limit minus balance minus holds), `annualInterestRate`, `nextStatementDate` (left out when closed), `closedAt` (left out until closed), `currency`, and the account's `cards`. Credit card responses (`GET /api/credit-cards`, `GET /api/credit-cards/{cardReference}`) keep only the card's own fields, `creditAccountNumber`, and `spendingLimits`.
- An authorization that would take the balance plus holds over the credit limit is rejected with `409 Conflict`. The check uses the amount held, after any FX conversion.
- A refund lowers the balance. A refund after the purchase was already repaid leaves a negative balance, a credit balance: the bank owes the customer, and the available credit is higher than the limit until it is spent.
- `POST /api/credit-accounts/{accountNumber}/repayments` moves money from one of the customer's current accounts to the credit account. The `amount` is in the credit account's currency. It works whatever the cards' statuses are, as long as the credit account is open.
- If the current account is in another currency, the request must include an FX rate lock whose base is the credit account's currency, and the account is debited the converted amount. A lock sent for a same-currency repayment is rejected.
- A repayment larger than the outstanding balance is rejected with `409 Conflict`, as is one larger than the current account's balance.
- Repayments appear as `CREDIT_CARD_REPAYMENT` in both the current account's history and the credit account's transactions.
- `POST /api/credit-accounts/{accountNumber}/payouts` with a `destinationAccountNumber` pays the whole credit balance into one of the customer's current accounts, less any credit held for card payments, so a later capture can't turn paid-out credit into debt. The request has no amount: it always pays out everything the bank can. Without a credit balance it is rejected with `409 Conflict`.
- A payout to an account in another currency needs an FX rate lock whose base is the credit account's currency, and the account is credited the converted amount.
- Payouts appear as `CREDIT_CARD_PAYOUT` in both the current account's history and the credit account's transactions.

## Credit card statements

- **Cycle.** Each credit account gets a statement once a month, on the day of the month it was opened, capped at the 28th. An account opened on January 31 gets statements on the 28th. A cycle runs from the previous statement date (or the opening date) up to, but not including, the next statement date.
- **Job.** A job runs every day at 00:15 UTC. It closes every account whose statement date has come, and charges the late fee on a latest statement whose due date has passed. If the job missed days, it catches up and closes each missed cycle in order. It also runs once when the application starts, so a night missed while the application was down is caught up right away. The schedule can be changed with `credit-statements.cron`, and `scheduling.enabled: false` turns scheduling off. Days are UTC.
- **Due date.** 25 days after the statement date (`credit-account.payment-due-days`). It matters twice:
  - Paying the statement's closing balance in full by the due date keeps the grace period.
  - Paying at least the minimum payment by the due date avoids the late fee.
- **Paid in full** means that repayments and refunds between the statement date and the due date (inclusive) add up to at least the closing balance. A statement with a closing balance of 0 or less is always paid in full. New purchases made in that time don't have to be paid.
- **Payment outcome.** Each statement shows those repayments and refunds as `paymentsTowardStatement` and its `paymentOutcome`: `PAID_IN_FULL` as soon as they reach the closing balance, `OPEN` until the due date otherwise, then `PARTIALLY_PAID` (at least the minimum) or `MISSED`. After the due date it never changes: a later payment counts toward the next statement, which carried the unpaid rest.
- **Grace period.** It works like a switch:
  - It starts ON. While it's ON, a cycle has no interest.
  - It turns OFF when a statement isn't paid in full by its due date. That cycle and the following ones are charged interest.
  - It turns back ON after a statement is paid in full by its due date, but only from the next cycle. The cycle in which the customer paid still has interest, up to the day of the payment.
  - When a cycle closes, it has no interest only if both the previous statement and the one before it were paid in full.

  ```mermaid
  stateDiagram-v2
      state "Grace period ON<br/>no interest" as ON
      state "Grace period OFF<br/>interest every cycle" as OFF
      [*] --> ON
      ON --> OFF: a statement isn't paid in full by its due date
      OFF --> ON: a statement is paid in full by its due date, from the next cycle
  ```

- **Interest** = the sum of the daily balances × annual rate / 365, rounded to 2 decimals. The daily balance is the balance at the end of each day. A day with a credit balance counts as 0. The rate is the bank default per currency (`credit-account.default-annual-interest-rates`). Interest is added to the balance, so unpaid interest is charged interest in later cycles.
- **Interest can take the balance over the credit limit.**
- **Minimum payment** = 3% of the closing balance (`minimum-payment-percent`), at least the currency's floor (`minimum-payment-floors`, for example 25 USD), and at most the closing balance. It's 0 when the closing balance is 0 or less.
- A statement shows the period, statement date, due date, opening and closing balance, average daily balance, interest charged, minimum payment, late fee charged, and currency. `GET /api/credit-accounts/{accountNumber}/statements` lists them newest first, with pagination, and `GET /api/credit-statements/{statementReference}` opens one by its reference.
- **Lines.** `GET /api/credit-statements/{statementReference}/lines` lists the movements of the cycle, oldest first, with pagination: purchases, refunds, repayments, late fees, and the statement's own interest charge as the last line. The opening balance plus the lines always equals the closing balance.
- A statement's interest is posted just after its statement date (when the job runs), so by date it falls in the next cycle. The lines put it on the statement that charged it, and leave the previous statement's interest out.

### Worked example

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

### One closing, step by step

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

### Statement lines

The lines of statements 2 and 3 from the example:

| Statement | Opening | Lines | Closing |
|---|---|---|---|
| Statement 2 (Feb 15 – Mar 15) | 600.00 | `CREDIT_CARD_REPAYMENT` 25.00 CREDIT (Mar 1), `CREDIT_CARD_INTEREST` 11.26 DEBIT (posted Mar 15) | 586.26 |
| Statement 3 (Mar 15 – Apr 15) | 586.26 | `CREDIT_CARD_REPAYMENT` 586.26 CREDIT (Mar 30), `CREDIT_CARD_INTEREST` 6.02 DEBIT (posted Apr 15) | 6.02 |

On the credit account, DEBIT raises what the customer owes and CREDIT lowers it. The 11.26 posted on Mar 15 falls inside statement 3's period by date, but it belongs to statement 2, so it is listed only there.

### Late fee

- **When.** A statement gets a late fee when the repayments and refunds between its statement date and its due date (inclusive) add up to less than its minimum payment. The job charges it on its first run after the due date. A statement with a minimum payment of 0 never gets one.
- **Amount.** A fixed fee per currency (`credit-account.late-fees`, for example 25 USD), but never more than the missed minimum payment.
- **Once.** A statement gets at most one late fee. It shows on that statement as `lateFeeCharged`, which is 0 until a fee is charged.
- **On the next statement.** The fee is posted in the open cycle, so it appears as a `CREDIT_CARD_LATE_FEE` line on the next statement, adds to its closing balance, and is charged interest like a purchase. It can take the balance over the credit limit.
- **Catch-up.** If the job was down on the day after the due date, the fee is charged the next time the account's cycle closes (or when a payoff quote is asked for), just before the new statement is written.

In the worked example, if the customer had paid nothing by Mar 12, then on Mar 13 a 25.00 fee would have been charged for statement 1. Statement 2 would then show it as a line, with its interest and closing balance including it.

## Closing a credit account

- **Quote.** `POST /api/credit-accounts/{accountNumber}/payoff-quotes` returns what closing costs today: the `balance`, the `accruedInterest` from the last statement up to and including today, and the `payoffAmount`, their sum. A negative payoff amount is a credit balance the bank pays back. If a statement is due but the job hasn't run yet, the quote closes that statement first, and charges any late fee that was missed.
- Accrued interest follows the statement rules, with one addition: a previous statement that isn't due yet counts as paid, because the payoff pays it now.
- **Validity.** A quote is valid until the next midnight UTC (`expiresAt`), and only while the payoff amount stays as quoted: a purchase, repayment, or payout after the quote changes it and makes the quote stale. A change that leaves the amount the same keeps the quote good, such as a new credit limit or a purchase refunded in full after the quote. Asking for a quote changes nothing, and the account keeps working normally.
- **Close.** `POST /api/credit-accounts/{accountNumber}/close` with the `quoteId` and a `payoffAccountNumber`, one of the customer's current accounts, does everything in one transaction: it posts the accrued interest, writes a closing statement, takes the payoff amount from the account (or pays a credit balance into it), and closes the credit account and every card on it that isn't already closed. An expired or stale quote, or a quote for another credit account, is rejected with `409 Conflict` and nothing changes.
- If the payoff account is in another currency, an FX rate lock whose base is the credit account's currency is required, as for repayments.
- While card payments are on hold, quotes and closing are rejected with `409 Conflict` (`Credit account has holds`). They work again once the holds are captured, released, or expired.
- **Closing statement.** It covers the last statement date up to and including the closing day, with a closing balance and minimum payment of 0. Its lines add up like any statement's, ending with the interest and the payoff.
- **After closing.** Every card on the account is `CLOSED`, and the credit account takes no more money movement: purchases, repayments, payouts, new quotes, and another close are rejected with `409 Conflict`. The credit account, its cards, its transactions, and its statements stay readable. The statement job skips closed accounts.
- **Refunds after closing.** A merchant refund of a purchase made on a closed Credit Account goes to the payoff account, the way a bank returns a credit that arrives after closing. If that account is closed too, the refund goes on to that account's payout account, until it reaches an open account.
- Closing only the card with `PATCH /api/credit-cards/{cardReference}/status/CLOSED` doesn't close the credit account: the debt stays and statements continue.
