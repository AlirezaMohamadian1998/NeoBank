---
status: accepted
supersedes: ADR-0001 (in part)
---

# Overdue Installments charge daily Penalty Interest as well as a Late Fee

ADR-0001 said lateness costs only a one-off Late Fee. The schedule still stays fixed, but an Overdue Installment now also
owes Penalty Interest for each day past its Due Date: the Installment amount times the Loan's rate plus a margin, over
365 days, with no cap and never on fees or earlier Penalty Interest. The Late Fee is charged once the Late Fee Waiting
Period has passed. Both are collected with the Installment as one item. We added it because a customer months behind
otherwise paid nothing for the delay, which is the cost ADR-0001 accepted; real lenders charge default interest for
exactly this.
