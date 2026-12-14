# Cross-currency movements balance through per-currency FX clearing accounts

A Cross-currency movement posts the customer's legs in each account's own currency, then `postFxClearing` posts one
offsetting leg per currency on that currency's FX_CLEARING Internal Account, so the debits equal the credits
within every currency (four entries for a two-currency Transfer). We chose this over posting the two customer legs in
different currencies, which leaves each currency unbalanced and makes the ledger impossible to check per currency.
The clearing accounts carry the bank's currency position; there is no FX profit-and-loss or revaluation of that
position yet.
