# Cookie sessions for the web app, bearer JWT for API clients

The web app logs in with a server-side session in an HttpOnly cookie, stored in Redis through Spring Session. API clients
such as Postman and scripts keep the bearer JWT, now issued by `POST /api/auth/token`. Two Spring Security filter chains
serve them: a request with an `Authorization: Bearer` header goes to the stateless JWT chain, everything else to the
session chain, which requires a CSRF token on every state-changing request, registration and login included.
We chose a cookie for the browser because script on the page can't read it, and logout and idle timeout end a session
at once, which a bearer token can't do without a revocation list. We kept the bearer token because cookies and CSRF
are awkward for non-browser clients. The cost is two chains to keep in step and a 15-minute bearer token that can't be
revoked; refresh and revocation are deferred until a mobile app needs them.

Sessions live in Redis rather than in memory so they survive a restart and work across instances, with append-only
persistence so a Redis restart doesn't log everyone out. The failed-login lock uses the same Redis: an atomic counter
per customer id, incremented before the password is checked so parallel attempts can't exceed the limit, with an
expiry on every key and no key for unknown emails. Keying by customer id rather than by email means every spelling the
`customers.email` collation treats as equal shares one counter; that collation was made accent-sensitive at the same
time, so only differently cased spellings reach one account.

Later, sessions were indexed by customer email (Spring Session's indexed Redis repository) so customers can list and
end their sessions, keep at most five, and end the others when they change the password. The index needs Redis
keyspace notifications, which a managed Redis may have to turn on itself. A password version per customer in Redis,
carried by each session and as a `pwv` claim in each token, lets a password change end old sessions and old bearer
tokens at once, at the cost of one Redis read per request. Ending a single token stays with the deferred refresh
tokens. The version later moved to a column on the customer row, raised in the same transaction as the new password,
so losing Redis data can't bring old sessions and tokens back; each request now reads it from PostgreSQL instead.
