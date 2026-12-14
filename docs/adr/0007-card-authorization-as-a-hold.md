# A card Authorization is a Hold on the ledger account, not a pending transaction

An Authorization reserves its amount in `held_amount` on the funding ledger account and posts nothing; the Capture posts
the real entries (at most the authorized amount) and removes the Hold in the same step, and Release or Expiry just
removes it. Because the ledger's balance bounds count Holds as future debits, every debit (not only card payments)
respects reserved money, and the Ledger balance only ever shows posted money.
We chose this over posting a pending transaction at authorization and reversing or adjusting it at capture, which would
put entries in the ledger that later disappear. The cost is that a Hold has no entries of its own, so its history lives
on the Authorization.
