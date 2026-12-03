# NeoBank

A retail bank: customers hold accounts, cards, credit accounts and loans, and move money between them.

## Language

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
