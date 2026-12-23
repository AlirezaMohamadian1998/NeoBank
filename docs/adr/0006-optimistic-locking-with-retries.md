# Balances use optimistic locking with retries; workflows lock their aggregate row

Ledger balances are protected by `@Version` on `LedgerAccount`: two postings to the same account race, the loser gets a
version conflict, and the service method retries it with `@Retryable` (4 retries with backoff); when retries run out the
client gets a 503 with `Retry-After`. We chose this over locking every account row because most postings touch
different accounts and never wait for each other.
Workflows that read state and then decide (a Loan's Collection, Repayment or Payoff, applying for a Loan, a Credit
Account's statement or closing, a Deposit Account's Closing, an Interest Payment, an Authorization's Capture or Release,
a Purchase's Refund) instead take a pessimistic lock on their own row first, so the decision sees every committed
change. Rows that are only referenced (the other side's account) are read with a share
lock. The weak spot is a single row that almost every posting touches, such as an Internal Account: there, optimistic
locking turns load into retries and 503s.

Deposits and Withdrawals change one customer account and nothing else a customer owns, so they lock its ledger account
first: a [load test](../load-test.md) of 50 parallel deposits to one account failed 9–14% of them with retries alone and
none with the lock. Operations on two accounts, such as a Transfer, keep only the version check, because locking both
would need a fixed order to avoid deadlocks. The version stays on every account and still rejects any stale write.
