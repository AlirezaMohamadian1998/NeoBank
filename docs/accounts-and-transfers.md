# Accounts and money movement

## Accounts

- An account is `CURRENT` or `SAVINGS`, with an optional name.
- Its currency is chosen when it is opened and never changes.
- Account numbers are random 14-digit numbers, unique across current, savings, and credit accounts.
- Account responses show the `balance` and the `availableBalance`, which is the balance minus money held for card payments. Held money can't be spent: withdrawals, transfers, card payments, loan collections, and loan payoffs only use the available balance.
- Savings accounts earn interest and also show `savingsInterest`, see [Savings interest](savings-interest.md#savings-interest). Cards, loans, and credit card repayments and payouts use current accounts only.
- Account responses show the `status`: `ACTIVE`, `FROZEN`, or `CLOSED`.

### Freezing

- `POST /api/accounts/{accountNumber}/freeze` and `POST .../unfreeze` let the owner stop money from leaving the account and allow it again. Both return `200 OK` with the account. Freezing a frozen account, unfreezing an active one, or either on a closed account is rejected with `409 Conflict`.
- A frozen account rejects withdrawals, transfers out, card payments with its debit cards, credit card repayments from it, loan repayments and payoffs, and new debit cards, with `409 Conflict`. It can't take a new loan or become a loan's repayment account.
- Money still comes in: deposits, incoming transfers, refunds, card sales, and savings interest. Card payments authorized before the freeze can still be captured, released, or expire.
- Loan collection from a frozen repayment account is missed, so late fees and penalty interest apply as usual.

### Closing

- `POST /api/accounts/{accountNumber}/close` with a `payoutAccountNumber` and an optional `lockId` closes the account for good. It needs an `Idempotency-Key`. The payout account is another of the customer's open accounts, current or savings, in any currency; a frozen one is fine.
- In one transaction it pays a savings account the interest earned so far in the current period, pays the whole balance out to the payout account as an `ACCOUNT_CLOSING_PAYOUT` transaction, closes the account's debit cards, and closes the account.
- A `lockId` (an FX rate lock whose base is the closing account's currency) is needed only when the currencies differ and there is money to pay out. A lock sent when nothing is converted is rejected with `400 Bad Request`.
- It returns `200 OK` with the `accountNumber`, `closedAt`, the `payoutAccountNumber`, and the `payout`: its `transactionReference`, the amount taken and credited with their currencies, and the `fxRate` when converted. An empty account closes without a payout, and the response leaves `payout` out.
- Closing is rejected with `409 Conflict` while the account is frozen or already closed, the payout account is closed, money is held for its card payments, card payments into it wait for capture, or an active loan repays from it. Paying out to the account itself is rejected with `400 Bad Request`, and another customer's account gives `404 Not Found`.
- **After closing.** The account stays listed with status `CLOSED`, its `closedAt`, and its `payoutAccountNumber`, and its transactions stay readable. Deposits, withdrawals, and transfers to or from it are rejected with `409 Conflict`. A refund of a purchase paid from it goes to its payout account, and on along the chain of payout accounts if that one has closed since. A closed savings account shows no `savingsInterest`, and the savings interest job skips it.

## Deposits and withdrawals

- The request names the amount and the currency of the cash (`requestedCurrency`).
- The bank side is the internal settlement account in that currency. The customer's account is credited or debited in its own currency.
- When the two currencies differ, the request must include an FX rate lock whose base is the requested currency. A lock sent for a same-currency operation is rejected with `400 Bad Request`.
- A withdrawal larger than the balance is rejected with `409 Conflict`.

## Transfers

- A transfer can go to any NeoBank account by its account number, including other customers' accounts, but not to the source account itself.
- The amount is given in the request's `currency`, which can differ from both accounts. The source is debited and the destination credited, each in its own currency.
- If any of the three currencies differ, an FX rate lock with the request's currency as its base is required.
- A transfer larger than the source balance is rejected with `409 Conflict`.
- A transfer to another customer sends them a "You received" email with the credited amount in their account's currency, the sender's name, and the receiving account's name and last four digits. Transfers between a customer's own accounts send nothing.

## FX rate locks

- `POST /api/fx/rate-locks?base=USD` returns the current rates from the base currency to every supported currency, with a lock ID.
- A lock belongs to the customer who created it and prices one operation. It expires after five minutes.
- An unknown, expired, or already used lock is rejected with `409 Conflict`. Retrying a request with the same `Idempotency-Key` still returns its original result, even though its lock is used.
