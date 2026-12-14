# Money-moving requests take a client idempotency key, scoped per customer and kept 24 hours

Every request that moves money takes an `Idempotency-Key` header. The key is stored per customer with a hash of the
request and the reference of its result, in the same transaction as the movement: the same key with the same request
returns the stored result, and with a different request it is rejected. Keys are scoped per customer so one customer
can't collide with or probe another's keys. Records are deleted after 24 hours, like real banks keep keys for about a
day; a key replayed after that is a new request. The server's `created_at`, not a time-ordered key (UUIDv7), decides
age, because keys are chosen by the client.
