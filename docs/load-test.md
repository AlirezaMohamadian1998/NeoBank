# Load test

[deposits.js](../load-test/deposits.js) has 50 clients deposit in parallel for 20 seconds, each sending its next deposit as soon as the last one is answered. It does this twice: first every client has its own account, then all 50 share one. Every deposit also posts to the same internal settlement account.

## Results

The first test showed two weak spots: the outbox fell far behind, and deposits to one account failed. "Before" is the version it was run on, "after" is the version with the changes below.

| | Before | After |
|---|---|---|
| **Own account each** | | |
| Deposits per second | about 700 | about 600 |
| Failed | 0% | 0% |
| 95% answered within | 91–95 ms | 109–111 ms |
| **One shared account** | | |
| Successful deposits per second | 64–94 | 106–120 |
| Failed | 9–14% | 0% |
| Median response time | 11–16 ms | 415–464 ms |
| 95% answered within | 3.1–3.4 s | 0.5–0.6 s |
| **Events** | | |
| Sent to Kafka per second | about 170 | about 830 |
| Everything caught up after the test | after minutes | within about 20 seconds |

These are two or three runs of each version on a warmed-up app, on 23 December 2026.

- **Parallel deposits don't conflict on the settlement account.** They all post to it, and with an account each none failed. That is what append-only internal accounts are for ([ADR 0012](adr/0012-append-only-internal-accounts.md)).
- **Deposits to one account now queue.** Before, all but one of the parallel deposits lost the version check and retried with growing pauses until some gave up with a `503`. Deposits and withdrawals now lock the balance first ([ADR 0006](adr/0006-optimistic-locking-with-retries.md)). The median is higher because every client waits its turn, instead of a few being fast while others fail. Transfers and card payments still use the version check with retries.
- **The outbox and its consumers keep up.** The publisher sends 500 events per run instead of 100 and marks them in groups. The consumers for internal balances and the Inbox handle up to 500 events in one transaction instead of one each.
- **The price is about 15% fewer deposits per second with an account each.** Most of the event work used to wait until after the test; now it shares the laptop with the deposits while they run, and each deposit has one more query for the lock.
- **The ledger stayed correct.** After 26,010 deposits every transaction balanced, and once the events were handled the settlement account's projected balance equalled the sum of its entries. This was checked on the first version.

A connection pool of 20 instead of 10, and quicker retries, were tried too. Neither helped, so neither was kept.

The app, PostgreSQL, Redis, Kafka, and the test itself shared one laptop (Intel i7-12650H, 16 GB of memory) with default settings, so the numbers show how the design behaves, not what a server could do. In the "before" runs a few of the shared-account failures were connection timeouts of the laptop's Docker network rather than a `503`.

## Running it

Start the app and its containers as described in the [README](../README.md#running-locally), then:

```bash
docker run --rm -i --add-host=host.docker.internal:host-gateway grafana/k6:1.4.0 run - < load-test/deposits.js
```

It signs up a new customer, reads the signup link from Mailpit, and leaves its accounts and deposits in the database. The results above ran without the local profile, which logs every SQL statement and is slower. `APP_URL` and `MAILPIT_URL` (passed with `-e`) point it somewhere else.
