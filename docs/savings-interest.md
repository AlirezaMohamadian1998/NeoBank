# Savings interest

A savings account is easy access: money goes in and out at any time, nothing is locked, and the rate is variable. It earns interest on each day's balance, paid into the account once a month.

## Rates

- Each currency has an interest rate schedule: an effective date, a minimum balance, and tiers. A tier is a band of the balance with its own annual rate. The first band starts at 0 and the last one has no upper limit.
- A schedule applies from its effective date on, until the next schedule of the same currency takes effect. Days before a currency's first schedule earn nothing.
- `GET /api/savings/interest-rates` returns the schedule in force today for every currency. The seeded schedules, in force from 2026-12-04:

| Currency | Minimum balance | Tiers |
|---|---|---|
| TRY | 2,500 | 35% up to 50,000, 40% from 50,000 to 250,000, 45% above 250,000 |
| USD, EUR, GBP | 250 | 0.5% up to 10,000, 1.5% above 10,000 |

- To change rates, add a new schedule with a later effective date in an insert-only Flyway migration. Old schedules stay, because paid periods point at them.

## Earning

- **Daily balance.** The balance at the end of each day, UTC. Money that comes in and goes out on the same day earns nothing.
- **Minimum balance.** A day below the minimum earns nothing. A day at or above it earns on the whole balance.
- **Tiers.** Each tier earns only on the part of the balance inside its band. With 60,000 TRY, 50,000 earns 35% and the 10,000 above it earns 40%.
- **Daily interest** = the part of the balance in the tier × the tier's annual rate / 365, also in leap years.
- **Breakdown.** A period's interest is split into one line per schedule and tier it used. Each line adds up its days at full precision and is rounded down to cents once. The payment is the sum of the lines, so the breakdown always adds up to it. Cents lost to rounding aren't carried over.
- When a schedule takes effect in the middle of a period, its lines carry the dates it applied: one set of lines up to the change and another from it.

## Payment

- **Payment day.** The day of the month the account was opened, capped at the 28th. An account opened on January 31 is paid on the 28th.
- **Period.** From one payment day up to, but not including, the next. The first period starts on the day the account was opened. Interest paid on a payment day is part of that day's balance, so it earns interest from then on.
- **Job.** A job runs every day at 01:00 UTC and once at startup, and pays every finished period, each with its own record, even when it earned 0.00. Only interest above 0.00 is posted, as a `SAVINGS_INTEREST` transaction. The schedule can be changed with `savings-interest.cron`.
- **Catch-up.** If the job missed days, it pays each missed period separately, in order. The payment is posted on the day it runs, while its record keeps the real period dates.
- **Older accounts.** A savings account opened before its currency's first schedule keeps its own payment day. Periods that end on or before the day the schedule takes effect are skipped without a record, and the first period that overlaps it earns only from the effective date.

## Worked example

A TRY savings account opened on January 15 with 60,000. On February 4 the customer withdraws 58,000, leaving 2,000, below the minimum.

| Days | Daily balance | Earns |
|---|---|---|
| Jan 15 – Feb 3 (20 days) | 60,000 | 50,000 at 35% and 10,000 at 40% |
| Feb 4 – Feb 14 (11 days) | 2,000 | nothing, below the 2,500 minimum |

On February 15 the job pays the period Jan 15 – Feb 15:

| Line | Calculation | Amount |
|---|---|---|
| Tier from 0 at 35% | 50,000 × 0.35 / 365 × 20 = 958.904... | 958.90 |
| Tier from 50,000 at 40% | 10,000 × 0.40 / 365 × 20 = 219.178... | 219.17 |
| Payment | sum of the lines | 1,178.07 |

## What the customer sees

- A savings account's response adds `savingsInterest`: the `accruedInterest` of the current period so far (up to yesterday), its `accruedBreakdown` with the same lines and rounding as the payment, each with its rate and dates, and the `nextPaymentDate`. Current accounts don't have it, and neither does a savings account whose currency has no schedule in force yet.
- A finished period the job hasn't paid yet, for example before 01:00 on the payment day, isn't counted as accrued; the job pays it.
- The payment appears as `SAVINGS_INTEREST` in the account's history. Its detail adds the `periodStart`, `periodEnd`, and `breakdown` (see [Transaction detail](transactions.md#transaction-detail)).
