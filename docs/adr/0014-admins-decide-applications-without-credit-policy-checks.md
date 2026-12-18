# Admins decide Applications without automatic credit policy checks

Loans and credit cards used to be given out instantly by rules: a loan was refused once the customer had 2 active
loans (`loan.max-active-loans`) or an overdue installment, and a credit card opened at the bank's default limit. Now
the customer applies, and an Admin approves or declines every Loan Application, Credit Card Application, and Credit
Limit Increase. The old rules are gone, not kept as a first filter: no maximum number of loans, no overdue check, and
no score. The Admin decides with the customer's Credit History (how every loan and credit card was repaid) and monthly
cash flow in front of them, and sets the credit limit of a new card.

What the code still checks are facts, not judgement: the accounts are the customer's own, open, unfrozen, and in one
currency, and the principal and term are within the bank's range. These are checked when applying, and the mutable ones
again at approval, where a frozen or closed account declines the Application on its own. The only other rule is one
pending Application per kind, which stops duplicates rather than judging the customer.

The alternative was keeping the rules and sending only what they let through to an Admin, or approving automatically
when the rules pass. A real bank does that, with a credit score and a policy engine. Here the rules were a placeholder
for that judgement: a fixed limit of 2 loans says nothing about whether this customer can afford a third, and a manual
decision with the history in view is closer to how a small lender works. The cost is that every Application waits for
a person, and nothing stops an Admin from approving something the old rules would have refused. Adding a policy later
means a check that runs before the Admin sees the Application, and can either decline on its own, like the integrity
checks at approval already do, or only flag it for the Admin.
