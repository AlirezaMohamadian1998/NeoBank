# Load test

[deposits.js](../load-test/deposits.js) has 50 clients deposit in parallel for 20 seconds, each sending its next deposit as soon as the last one is answered. It does this twice: first every client has its own account, then all 50 share one. Every deposit also posts to the same internal settlement account.

## Results

| | Own account each | One shared account |
|---|---|---|
| Deposits per second | about 700 | about 70 |
| Failed | 0% | 10–14% |
| Median response time | 67–69 ms | 12–16 ms |
| 95th percentile | 91–95 ms | 3.2–3.4 s |
| 99th percentile | 114–121 ms | 3.5–3.8 s |

These are two runs on a warmed-up app, on 23 December 2026. A first run on a freshly started app reached about 470 deposits per second, also with no failures.

- **Parallel deposits don't conflict on the settlement account.** They all post to it, and none failed. That is what append-only internal accounts are for ([ADR 0012](adr/0012-append-only-internal-accounts.md)).
- **Deposits to one account do conflict.** Its balance is one row with a version, so most of the 50 clients lose each round and retry with growing pauses. When the retries run out, the client gets a `503` with `Retry-After` and can safely send the same request again. Real customers don't send 50 deposits at once, so this is the worst case, not the normal one.
- **The outbox publisher is the slowest part.** A deposit records two events, and the publisher sent about 170 events per second, so it keeps up with about 85 deposits per second. The rest waited in the outbox, up to 25,000 events, and went out within about three minutes. Until then emails, Notifications, and internal balances are late, but nothing is lost.
- **The ledger stayed correct.** After 26,010 deposits every transaction balanced, and once the outbox was empty the settlement account's projected balance equalled the sum of its entries.

The app, PostgreSQL, Redis, Kafka, and the test itself shared one laptop (Intel i7-12650H, 16 GB of memory) with default settings, so the numbers show how the design behaves, not what a server could do. In the shared-account part a few of the failures were connection timeouts of the laptop's Docker network rather than a `503`.

## Running it

Start the app and its containers as described in the [README](../README.md#running-locally), then:

```bash
docker run --rm -i --add-host=host.docker.internal:host-gateway grafana/k6:1.4.0 run - < load-test/deposits.js
```

It signs up a new customer, reads the signup link from Mailpit, and leaves its accounts and deposits in the database. The results above ran without the local profile, which logs every SQL statement and is slower. `APP_URL` and `MAILPIT_URL` (passed with `-e`) point it somewhere else.
