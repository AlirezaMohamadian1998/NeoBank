# Shared state lives in Redis; only provider FX rates stay in process memory

Anything every instance must see the same way is kept in Redis: web sessions, login lockout and IP rate limits, signup
and reset link tokens, FX Rate Locks, Payoff Quotes, and the ShedLock locks that let each scheduled job run on one
instance at a time. We chose Redis because these are short-lived values with a TTL that break with two or more
instances when kept in memory, and a database table would need its own expiry and cleanup.
Provider FX rates stay in an in-process Caffeine cache: every instance can fetch the same hourly rates on its own, so
sharing them buys nothing. Anything that must never be lost (balances, the password version) belongs in PostgreSQL,
not Redis.
