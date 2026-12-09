# NeoBank

A retail bank: customers hold accounts, cards, credit accounts and loans, and move money between them.

## Language

### Sign-in

**Signup**:
Becoming a customer: asking for a Signup Link for an email address, then using it to choose a name and password.
_Avoid_: Registration, onboarding, sign-up

**Signup Link**:
A single-use, time-limited link mailed to an email address; whoever opens it can finish Signup for that address.
_Avoid_: Verification link, activation link, confirmation link

**Password Reset**:
A customer choosing a new password through a Reset Link without knowing the old one; it signs them out everywhere and ends any Login Lockout.
_Avoid_: Password recovery, forgot password

**Reset Link**:
A single-use link mailed to a customer that allows one Password Reset, valid for a short time and only until the password next changes.
_Avoid_: Recovery link, reset token

**Login Lockout**:
A customer's sign-in and password checks being refused for a while after too many wrong passwords, even with the right one.
_Avoid_: Account lock, lock, block, freeze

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
The automatic end of an Authorization that was neither captured nor released within its hold period, which removes its Hold.
_Avoid_: Lapse, timeout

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

### Deposit accounts

**Deposit Account**:
A Current Account or Savings Account, which holds the customer's own money.
_Avoid_: Account (alone), customer account

**Freeze**:
The owner stopping money from leaving a card or Deposit Account until they unfreeze it; a frozen Deposit Account still takes money in and its Accrued Interest keeps growing.
_Avoid_: Block, lock, suspension

**Closing**:
The owner ending a Deposit Account for good, after its money is paid out to a Payout Account.
_Avoid_: Closure, termination, deactivation

**Payout Account**:
The account a closed Deposit Account's money went to, which also receives anything owed to the closed account later.
_Avoid_: Payoff account, target account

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
