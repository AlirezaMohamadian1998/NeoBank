---
status: superseded in part by ADR-0011 (lateness now also charges Penalty Interest)
---

# Loans use a fixed repayment schedule, not daily interest accrual

Each Loan's Installments, with their principal and interest parts, are fixed at Disbursement (standard amortization).
Paying late never changes the schedule or adds interest. Lateness costs only a one-off Late Fee per Overdue Installment.
Paying the next Installment early doesn't reduce its interest either. Only a full Payoff drops future interest.
We chose this over daily accrual on the outstanding principal because it keeps every Installment amount known up front,
makes Collection a simple whole-item debit, and avoids recalculating the schedule. The cost is that a customer who is
months behind pays no extra interest for the delay.
