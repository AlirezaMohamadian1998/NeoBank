# Notifications and Inbox

Customers have an in-app Inbox of Notifications for money movements, Credit Statements, Payment Reminders, and Failed Collections. Emails stay separate and cover signup, password resets and changes, Incoming Transfers, Failed Collections, and Application decisions.

## Reading the Inbox

- `GET /api/customers/me/notifications` returns the customer's Notifications, newest first, paginated. Pass `?unread=true` to list only unread ones.
- `GET /api/customers/me/notifications/unread-count` returns how many are still unread.
- `POST /api/customers/me/notifications/{notificationReference}/read` marks one Notification read. Marking one that is already read changes nothing. Another customer's reference or an unknown one gives `404 Not Found`.
- `POST /api/customers/me/notifications/read-all` marks every unread Notification for the customer read.
- Each Notification keeps its rendered title and message, its `kind`, a `targetReference`, an optional `dueDate` (on Payment Reminders and Failed Collections), `createdAt`, and `readAt` (omitted while unread). The text is written once and never re-rendered.
- Customers can't delete Notifications. A daily cleanup job removes Notifications older than 90 days (`inbox.retention`, `inbox.cleanup-cron`).

## What notifies and what stays silent

### Notifies in the Inbox

- **Deposits, withdrawals, and savings interest.** Notifies the account owner. Customer-started actions notify too so an unauthorized sign-in shows up.
- **Transfers between different customers.** Notifies both sender and recipient. On a cross-currency transfer, each side sees its own amount and currency.
- **Card payments.**
  - At authorization, the cardholder gets one Notification (`CARD_AUTHORIZATION`) for the held amount in their card account's currency, with neutral wording (payments to outside merchants are captured at once). The merchant gets nothing at authorization.
  - At capture, the merchant gets a Card Sale Notification (`TRANSACTION`). The cardholder is not notified again at capture. A customer paying their own merchant account with their own card gets the authorization Notification as cardholder and the Card Sale Notification as merchant.
  - If an uncaptured hold is released or expires, the cardholder gets a reversal Notification (`CARD_AUTHORIZATION_REVERSED`) saying the held money is available again. The merchant gets nothing.
- **Card refunds.** Notifies the cardholder (`Card Refund`) and the merchant (`Sale Refund`, naming the original sale's date and the card's last four digits). Refunding a purchase made with an own card into an own merchant account notifies only the cardholder.
- **Credit Account activity.** Repayments, payouts, interest, and late fees each produce one Notification for the account owner.
- **Loans.** Disbursements, repayments (automatic collections and manual repayments), and payoffs each produce one Notification for the borrower. A Failed Collection produces a `COLLECTION_FAILED` Notification on the installment's first failure, alongside the email.
- **Cycle Credit Statements.** Produces a `STATEMENT_ISSUED` Notification whenever the closing balance is non-zero (owed or in credit) or there was non-interest activity in the cycle.
- **Payment Reminders.** See [Payment Reminder timing](#payment-reminder-timing).

### Stays silent in the Inbox

- Transfers between one customer's own accounts.
- Account closing payouts.
- Internal loan charges (interest, late fees, and penalty interest), which are already part of the repayment or payoff that collects them.
- Dormant cycle Credit Statements with a zero balance and no activity in the cycle, and closing statements written when a Credit Account is closed.
- Application decisions (Approved and Declined), which are email-only. An approved Loan's payout still reaches the Inbox as a Loan Disbursement.
- Signup, password reset, and password change emails.

## Payment Reminder timing

A daily job runs at 00:20 UTC (`payment-reminders.cron`), between statements at 00:15 and loan collections at 00:30, and catches up on startup after downtime.

Reminders are checked again when they're delivered, so one delivered late says what's true now — and if the payment was already made or the due date has passed in the meantime, it is dropped without writing a Notification. Each reminder is written at most once.

- **Credit Statements (`STATEMENT_DUE_SOON`, `STATEMENT_DUE_TODAY`):**
  - Due in 1 to 3 days while not paid in full → `STATEMENT_DUE_SOON`. A missed night catches up on the remaining days before the due date.
  - Due today while still not paid in full → `STATEMENT_DUE_TODAY`. Goes out only on the due date itself.
  - When the minimum payment hasn't been met yet, the reminder gives both the remaining minimum to avoid a Late Fee and the remaining balance to pay in full to avoid interest. Once the minimum is met, it reminds the customer of the remaining balance to avoid interest. A statement paid in full gets no reminder.
- **Loan Installments (`INSTALLMENT_DUE_SOON`):**
  - Unpaid installments on non-closed loans due in 1 to 3 days.
  - On the due date itself, Collection or Failed Collection is the notification; an installment reminder delivered on or after the due date is dropped.

## Examples

- **Transfer (`TRANSACTION`, both sides):**
  - Sender: **Transfer Sent** — `You sent 400.00 TRY to Bob Jones from Private Account, ending in 0987.`
  - Recipient: **Incoming Transfer** — `Ada Lovelace sent you 10.00 USD. It's in Bob's USD Account, ending in 9876.`
- **Card payment (`CARD_AUTHORIZATION`):**
  - **Card Payment** — `Card payment: 75.00 TRY at Bob Shop with card ••4242.`
- **Reverted hold (`CARD_AUTHORIZATION_REVERSED`):**
  - **Card Payment Reverted** — `Your 75.00 TRY payment at Bob Shop with card ••4242 was released. The held money is available again.`
- **Cycle statement (`STATEMENT_ISSUED`):**
  - **Credit Statement Ready** — `Your statement is ready. Your balance is 1000.00 USD, with a minimum payment of 30.00 USD due by 2026-03-12.`
- **Statement reminder, minimum not met (`STATEMENT_DUE_SOON` / `STATEMENT_DUE_TODAY`):**
  - **Credit Statement Due Soon** — `Your minimum payment of 30.00 USD is due by 2026-03-12. Pay at least this amount to avoid a Late Fee, or 1000.00 USD in full to avoid interest.`
- **Statement reminder, minimum met (`STATEMENT_DUE_SOON` / `STATEMENT_DUE_TODAY`):**
  - **Credit Statement Due Soon** — `You've paid the minimum. Pay the remaining 900.00 USD by 2026-03-12 to avoid interest.`
- **Upcoming installment (`INSTALLMENT_DUE_SOON`):**
  - **Loan Installment Due Soon** — `Your installment of 3466.95 TRY will be collected from Private Account, ending in 0987 on 2026-03-15.`
- **Failed Collection (`COLLECTION_FAILED`):**
  - **Failed Collection** — `We couldn't collect your Loan installment due on 2026-03-15 because Bills Account, ending in 9900 didn't have enough money. 3466.95 TRY is needed to catch up.`

## Opening a Notification

No API paths are stored on Notifications. Clients map `kind` to a screen and open it with `targetReference`:

| `kind` | `targetReference` | Opened by | `dueDate` |
|---|---|---|---|
| `TRANSACTION` | Transaction reference | `GET /api/transactions/{transactionReference}` | omitted |
| `CARD_AUTHORIZATION`, `CARD_AUTHORIZATION_REVERSED` | Authorization reference | `GET /api/card-authorizations/{authorizationReference}` | omitted |
| `STATEMENT_ISSUED` | Statement reference | `GET /api/credit-statements/{statementReference}` | omitted |
| `STATEMENT_DUE_SOON`, `STATEMENT_DUE_TODAY` | Statement reference | `GET /api/credit-statements/{statementReference}` | statement due date |
| `INSTALLMENT_DUE_SOON`, `COLLECTION_FAILED` | Loan reference | `GET /api/loans/{loanReference}` | installment due date |
