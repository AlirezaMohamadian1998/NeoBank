# Cards

## Card lifecycle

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

## Card payments

A card payment has two steps. An **authorization** holds the money on the card's linked account; nothing is posted yet. A **capture** then posts the purchase, or a **release** or **expiry** gives the hold back. See [GLOSSARY.md](../GLOSSARY.md) for the terms.

```mermaid
stateDiagram-v2
    [*] --> AUTHORIZED: payment accepted, money held
    AUTHORIZED --> CAPTURED: merchant captures, purchase posted
    AUTHORIZED --> RELEASED: merchant releases, hold given back
    AUTHORIZED --> EXPIRED: 7 days pass, hold given back
```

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

### Capture and release

- `POST /api/accounts/{merchantAccountNumber}/card-authorizations/{authorizationReference}/capture` with an `amount` lets the owner of the merchant account take the money. It needs an `Idempotency-Key`. The amount is at most the authorized amount; the rest of the hold is released at once. It returns `201 Created` with the `purchaseReference`, the authorized and captured amounts, and the amount credited to the merchant account.
- An authorization is captured once. A capture over the authorized amount is rejected with `400 Bad Request`. A capture of an authorization that is already captured, released, or expired, or at or after its `expiresAt`, is rejected with `409 Conflict`.
- A capture still goes through if the card was frozen, blocked, or closed in the meantime.
- `POST .../{authorizationReference}/release` gives the whole hold back and returns `200 OK`. It needs no `Idempotency-Key`: releasing again returns the same response. Releasing a captured or expired authorization is rejected with `409 Conflict`.
- Another merchant's authorization, or an unknown one, gives `404 Not Found`.
- A merchant finds the authorizations to capture or release as `CREDIT` rows in `GET /api/card-authorizations`.
- A job runs every 10 minutes (`card-authorizations.cron`) and at startup, and expires every authorization still `AUTHORIZED` after its hold period, 7 days (`card-authorizations.hold-duration`).
- The purchase appears in the transaction lists when it is captured. Card Purchase and Card Sale rows and details show `authorizedAt` next to the capture time.

## Card spending limits

- Every card has a per-transaction limit and a daily limit, in the currency of its linked account.
- New cards get the bank's default limits for that currency. Defaults and maximums are configured per currency under `card.limits` and validated at startup.
- Customers can change both limits with `PUT /api/debit-cards/{cardReference}/spending-limits` (or `/api/credit-cards/...`), up to the bank maximum. Limits of closed or blocked cards can't be changed.
- On a credit card, spending limits are separate from the credit limit and aren't checked against it. A payment must fit all of them.
- A payment is checked at authorization against the amount held, after any FX conversion. A payment over either limit is rejected with `409 Conflict` and nothing is recorded.
- The day runs from midnight to midnight UTC.
- Refunds, releases, and expiries don't give back daily limit.
- Card responses include `spendingLimits` with both limits, `spentToday`, and the currency.
