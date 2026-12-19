# Transaction history and detail

## Transaction history

| Endpoint | Lists | Filters |
|---|---|---|
| `GET /api/transactions` | The customer's current and savings accounts, or one of them: deposits, withdrawals, transfers, debit card purchases and refunds, credit card repayments and payouts, loan payouts, repayments, and payoffs, savings interest, and account closing payouts | `accountNumber`, `type`, `direction`, `requestedCurrency`, `dateFrom`/`dateTo`, `appliedMin`/`appliedMax` |
| `GET /api/credit-accounts/{accountNumber}/transactions` | The whole credit account, for any period including the open cycle: purchases, refunds, repayments, payouts, interest, late fees, and the repayment or payout that closes the account | `type`, `dateFrom`/`dateTo` |
| `GET /api/cards/{cardReference}/transactions` | Purchases and refunds made with one card, debit or credit. Other cards on the same account and other movements are left out | `dateFrom`/`dateTo` |
| `GET /api/credit-statements/{statementReference}/lines` | One closed statement, see [Credit card statements](credit-cards.md#credit-card-statements) | none |

- Results are paginated. They are newest first by default, except statement lines, which are oldest first.
- They can be sorted by `createdAt` or `appliedAmount`, one field at a time. Rows with the same value are ordered by their ID in the same direction.
- `dateFrom` is inclusive and `dateTo` exclusive.
- An account, card, or statement that doesn't exist or belongs to another customer gives `404 Not Found`.
- `direction` is `DEBIT` (money out, or more owed on a credit card) or `CREDIT` (money in, or less owed). For example, `?type=CARD_PURCHASE&direction=CREDIT` lists a merchant's sales.

### Rows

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

## Transaction detail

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
