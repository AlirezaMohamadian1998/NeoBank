# NeoBank

A retail bank: customers hold accounts, cards, credit accounts and loans, and move money between them.

## Language

### Sign-in

**Signup**:
Becoming a customer: asking for a Signup Link for an email address, then using it to choose a Full Name and password.
_Avoid_: Registration, onboarding, sign-up

**Signup Link**:
A single-use, time-limited link mailed to an email address; whoever opens it can finish Signup for that address.
_Avoid_: Verification link, activation link, confirmation link

**Full Name**:
The name a customer chooses at Signup; other customers see it on their Transfers and in Incoming Transfer emails.
_Avoid_: Display name, username

**Password Reset**:
A customer choosing a new password through a Reset Link without knowing the old one; it signs them out everywhere and ends any Login Lockout.
_Avoid_: Password recovery, forgot password

**Reset Link**:
A single-use link mailed to a customer that allows one Password Reset, valid for a short time and only until the password next changes.
_Avoid_: Recovery link, reset token

**Login Lockout**:
A customer's sign-in and password checks being refused for a while after too many wrong passwords, even with the right one.
_Avoid_: Account lock, lock, block, freeze

### Cards

**Block**:
Ending a lost or stolen card for good: a blocked card can't be used or unblocked and its spending limits can't be changed; it can only be closed.
_Avoid_: Freeze, cancel, lock

**Card Replacement**:
A new credit card issued for a blocked or closed one, on the same Credit Account and with the same spending limits; the old card keeps its status.
_Avoid_: Reissue, renewal

**Debit Card**:
A card that spends from a Current Account, its Funding Account.
_Avoid_: Bank card, cash card

**Funding Account**:
The Current Account a Debit Card spends from.
_Avoid_: Linked account, source account

**Spending Limit**:
The most a card may spend in one Purchase (per-transaction) or in one day (daily), in its account's currency.
_Avoid_: Card limit, cap

### Card payments

**Purchase**:
A card payment to a merchant, seen from the cardholder's side: an Authorization followed by its Capture. The merchant's side of the same Purchase is a Card Sale.
_Avoid_: Card transaction, charge

**Card Sale**:
A captured Purchase seen from the receiving merchant's account.
_Avoid_: Merchant purchase, incoming card payment

**Authorization**:
The bank's approval of a card payment, which reserves the amount as a Hold until the merchant captures or releases it.
_Avoid_: Pre-authorization, pending payment, provision

**Hold**:
The amount an Authorization reserves on the card's funding account; it reduces the Available balance but moves no money.
_Avoid_: Block, blocked amount, reservation

**Capture**:
The merchant claiming an authorized amount, at most the authorized amount, which turns the Authorization into a posted Purchase.
_Avoid_: Settlement, clearing, finalization

**Release**:
The merchant dropping an Authorization without capturing it, which removes its Hold.
_Avoid_: Void, cancellation, reversal

**Expiry**:
The automatic end of something nobody acted on in time: an Authorization that was neither captured nor released within its hold period, which removes its Hold, or an Application nobody decided before its expiry time.
_Avoid_: Lapse, timeout

**Refund**:
A merchant at the bank giving back the whole of a captured Purchase.
_Avoid_: Reversal, chargeback, Payout

### Balances

**Ledger balance**:
The money actually posted to an account.
_Avoid_: Posted balance, current balance

**Available balance**:
The Ledger balance minus active Holds: what the customer can spend.
_Avoid_: Spendable balance, free balance

**Available credit**:
On a credit account, the credit limit minus the Ledger balance and active Holds.
_Avoid_: Remaining limit, open-to-buy

**Internal Account**:
An account the bank keeps for its own side of postings, such as settlement, FX clearing, income or expense; no customer owns it.
_Avoid_: GL account, system account, bank account

**Projected balance**:
An Internal Account's balance worked out from its entries, which can lag behind them for a moment.
_Avoid_: Ledger balance (for Internal Accounts), running balance, book balance

**Reconciliation**:
The daily check that every account's balance matches its entries, every transaction's debits equal its credits, and no Internal Account's entry is left out of its Projected balance.
_Avoid_: Audit, balance check

### Credit cards

**Credit Account**:
The bank lending to a customer up to a Credit Limit; it carries the balance owed and the Credit Statements.
_Avoid_: Credit line, card account

**Credit Card**:
The card that spends on a Credit Account.
_Avoid_: Charge card

**Credit Limit**:
The most a Credit Account may owe at once.
_Avoid_: Spending Limit, max balance

**Credit Statement**:
The monthly summary of a Credit Account's cycle: opening and closing balance, interest, Minimum Payment and Due Date.
_Avoid_: Bill, invoice

**Minimum Payment**:
The least the customer must repay by the Due Date to avoid a Late Fee.
_Avoid_: Minimum due, min pay

**Due Date**:
The last day to pay a Credit Statement's Minimum Payment, or a Loan Installment.
_Avoid_: Payment date, deadline

**Grace Period**:
The interest-free time on a Credit Account: purchases charge no interest while its Credit Statements are paid in full by their Due Dates.
_Avoid_: Interest-free period, grace days (for Loans)

**Repayment**:
The customer paying money into a Credit Account to reduce what they owe; on a Loan, the customer paying an Installment themselves instead of waiting for Collection.
_Avoid_: Payment (alone), top-up

**Payout**:
The bank paying a Credit Account's whole credit balance, money the customer has overpaid, out to a Deposit Account.
_Avoid_: Refund, withdrawal, Payoff

**Payoff**:
The customer paying everything owed on a Credit Account or Loan at once, at the amount of a Payoff Quote.
_Avoid_: Settlement, early repayment, Payout

**Payoff Quote**:
The amount needed for a Payoff, valid for a short time.
_Avoid_: Settlement quote, payoff amount

**Late Fee**:
A one-off charge when a Credit Statement's Minimum Payment, or a Loan Installment, is missed.
_Avoid_: Penalty, overdue charge

### Deposit accounts

**Deposit Account**:
A Current Account or Savings Account, which holds the customer's own money.
_Avoid_: Account (alone), customer account

**Freeze**:
The owner stopping money from leaving a card or Deposit Account until they unfreeze it; a frozen Deposit Account still takes money in and its Accrued Interest keeps growing.
_Avoid_: Lock, suspension

**Closing**:
The owner ending a Deposit Account for good, after its money is paid out to a Payout Account.
_Avoid_: Closure, termination, deactivation

**Payout Account**:
The account a closed Deposit Account's money went to, which also receives anything owed to the closed account later.
_Avoid_: Payoff account, target account

**Deposit**:
Money paid into a Deposit Account from outside the bank; a frozen account still takes it.
_Avoid_: Top-up, lodgement, credit

**Withdrawal**:
Money taken out of a Deposit Account to outside the bank, up to its Available balance.
_Avoid_: Cash-out, debit

**Transfer**:
Money moved from one of the customer's Deposit Accounts to another Deposit Account at the bank, theirs or someone else's.
_Avoid_: Payment, wire, remittance

**Incoming Transfer**:
A transfer from another customer arriving in one of the customer's Deposit Accounts.
_Avoid_: Money received, deposit, incoming payment

### Savings

**Savings Account**:
A customer's easy-access account that earns Savings Interest and can't fund cards or loans.
_Avoid_: Saving account

**Current Account**:
A customer's everyday account for payments, cards and loans; it earns no interest.
_Avoid_: Checking account, vadesiz

**Savings Interest**:
Interest the bank pays on a Savings Account.
_Avoid_: Interest (alone), deposit interest, yield

**Interest Rate Schedule**:
The Minimum Balance and Tiers for one currency from an effective date on.
_Avoid_: Rate card, rate plan

**Tier**:
A band of the Daily Balance that earns its own annual rate on the part of the balance inside it.
_Avoid_: Bracket, level

**Minimum Balance**:
The Daily Balance below which a day earns no Savings Interest.
_Avoid_: Threshold

**Daily Balance**:
A Savings Account's Ledger balance at the end of a day (UTC).
_Avoid_: End-of-day balance, closing balance

**Interest Period**:
The days from one Interest Payment day up to the next.
_Avoid_: Cycle, statement period

**Accrued Interest**:
Savings Interest earned in the current Interest Period but not yet paid.
_Avoid_: Pending interest, unpaid interest

**Interest Payment**:
The monthly posting of a period's Savings Interest into the Savings Account, with its per-Tier breakdown.
_Avoid_: Interest payout, interest credit

### FX

**Cross-currency**:
A movement whose amount is in a different currency from an account it touches; it needs an FX Rate Lock.
_Avoid_: Foreign, FX transaction

**FX Rate Lock**:
A rate the customer reserves for a short time before a Cross-currency movement, so the price can't change before they confirm.
_Avoid_: Quote, rate hold

### Loans

**Loan**:
Money lent once at Disbursement and paid back in fixed Installments.

**Loan Preview**:
What a Loan with given values would cost, worked out the way applying does, without taking it.
_Avoid_: Loan quote, quote, estimate

**Rate Band**:
A range of terms that shares one fixed annual rate; a Loan gets the rate of the first band its term fits in.
_Avoid_: Rate tier, pricing tier

**Disbursement**:
The loan amount being paid into the customer's Current Account.
_Avoid_: Payout, drawdown

**Installment**:
One scheduled payment of a Loan, with fixed principal and interest parts.
_Avoid_: EMI, payment

**Collection**:
The bank debiting a due Installment from the Loan's repayment account automatically.
_Avoid_: Direct debit, auto-pay

**Failed Collection**:
A Collection that couldn't take a due Installment because the repayment account was short of money or frozen.
_Avoid_: Missed collection, returned debit, bounced payment

**Overdue Installment**:
An Installment that is past its due date and not fully paid.
_Avoid_: Late installment, missed payment

**Penalty Interest**:
Extra interest an Overdue Installment owes for each day past its due date, at the Loan's rate plus a margin.
_Avoid_: Default interest, late interest

**Late Fee Waiting Period**:
The days after an Installment's Due Date before its Late Fee is charged.
_Avoid_: Grace Period, grace days

### Applications

**Application**:
A customer asking the bank for credit, as a Credit Card Application, a Loan Application or a Credit Limit Increase; an Admin approves or declines it.
_Avoid_: Request, approval request, ticket

**Credit Card Application**:
A customer asking for a Credit Card; its Approval opens a Credit Account with the Credit Limit the Admin sets.
_Avoid_: Credit Account Application, card request

**Loan Application**:
A customer asking for a Loan of an amount and term; its rate is fixed when applying, and Approval pays the Loan out.
_Avoid_: Loan request

**Credit Limit Increase**:
A customer asking for a higher Credit Limit on a Credit Account; the Admin may approve it in full or for less.
_Avoid_: Limit request, limit upgrade

**Approval**:
An Admin accepting an Application, which carries it out at once.
_Avoid_: Acceptance, sign-off

**Decline**:
Refusing an Application with a reason the customer sees: by an Admin, or by the bank itself when the Application can no longer be carried out.
_Avoid_: Reject, deny

**Cancel**:
The customer taking back their own pending Application.
_Avoid_: Withdraw, retract

**Credit History**:
Every Loan and Credit Account the customer has had with the bank, open or closed, and how they repaid them.
_Avoid_: Credit report, credit score

**Statement Payment Outcome**:
How a Credit Statement was paid by its Due Date: in full, partially (at least the Minimum Payment), missed, or not yet due.
_Avoid_: Payment status, statement status

### Inbox

**Notification**:
A stored in-app item in a customer's inbox about a money movement, a Credit Statement, a Failed Collection or a Payment Reminder.
_Avoid_: Alert, message, push

**Payment Reminder**:
A Notification a few days before, and for a Credit Statement also on, the due date of a Credit Statement not yet paid in full or an unpaid Installment.
_Avoid_: Due alert, bill reminder

### Administration

**Admin**:
A person the bank appoints to oversee and manage it; an Admin is not a Customer and holds no accounts.
_Avoid_: Staff, operator, back office, superuser

**Audit Log**:
The permanent, append-only record of who changed access to the bank or the state of an account or card, and of what Admins looked at.
_Avoid_: Activity log, security log, history

**Audit Event**:
One entry in the Audit Log: who acted, what they did, to what, when and from where.
_Avoid_: Activity, log entry

### Operations

**Job Run**:
One execution of a scheduled job, on its schedule or at startup, with how many of its items failed.
_Avoid_: Job execution, batch run

**Overdue Job**:
A scheduled job whose next run after its last Job Run should have started by now but hasn't.
_Avoid_: Missed job, late job

**Dead Letter**:
An event a consumer gave up on after its retries, kept aside so that it can be handled later.
_Avoid_: Failed message, poison message
