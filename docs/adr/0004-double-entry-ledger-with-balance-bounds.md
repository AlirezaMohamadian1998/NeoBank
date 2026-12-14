# Every account sits on a double-entry ledger account with optional balance bounds

Every Deposit Account, card, Credit Account, Loan and Internal Account is backed by one `LedgerAccount`, and money only
moves as a `BankTransaction` whose entries debit and credit those ledger accounts, so every movement balances.
What an account may do is expressed as an optional lowest and highest balance on its ledger account, not as
type-specific rules: a Current Account has a lowest balance of 0, a Credit Account has no lowest (a credit balance is
allowed) and a highest equal to its Credit Limit, a Loan can't go below 0 (no overpaying). Holds count as future
debits against the same bounds, so the Available balance and Available credit come from one rule.
We chose bounds over the earlier `negativeBalanceAllowed` flag and a separate credit-limit check so the ledger behaves
the same for every account type. The cost is that a rule which can't be written as a balance bound needs its own check.
