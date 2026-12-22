# Authentication

There are two ways to log in, each with its own Spring Security filter chain (see [ADR 0002](adr/0002-cookie-sessions-for-web-bearer-jwt-for-api.md)).

```mermaid
flowchart LR
    request[Request] -->|bearer header,<br/>or asking for a token| token[Token chain<br/>stateless, no CSRF token]
    request -->|anything else| session[Session chain<br/>session in Redis,<br/>CSRF token for every change]
    token & session --> path([Which path?])
    path -->|/api/admin/...<br/>/actuator/info| admin[Admins only]
    path -->|other protected paths| customer[Customers only]
```

- **Web app: cookie session.** `POST /api/auth/login` with `email` and `password` returns `204 No Content` and a `NEOBANK_SESSION` cookie (HttpOnly, Secure, SameSite=Lax). The session lives in Redis and ends after 15 minutes without a request, 12 hours after sign-in however active it is (`security.session.max-lifetime`), or at `POST /api/auth/logout`, which returns `204`. A session from before the 12-hour limit existed counts its 12 hours from its next request. Logging in replaces any earlier session and CSRF token. A customer can have up to five sessions at once (see [Sessions](#sessions)).
- **API clients (Postman, scripts): bearer token.** `POST /api/auth/token` with the same body returns a JWT (`accessToken`, `tokenType`, `expiresIn`). Send it as `Authorization: Bearer <token>`. It expires after 15 minutes. Only a password change ends it earlier.
- A request with an `Authorization: Bearer` header goes to the token chain, which is stateless and needs no CSRF token. `POST /api/auth/token` goes to the token chain too, so it needs no CSRF token. Every other request, including signup, password resets, and session login, goes to the session chain.
- On the session chain, every `POST`, `PUT`, `PATCH`, and `DELETE` needs a CSRF token. `GET /api/auth/csrf` returns `204` and sets an `XSRF-TOKEN` cookie; send its value back in the `X-XSRF-TOKEN` header. Without it the request gets `403 Forbidden`.
- Without a valid session or token, a protected endpoint returns `401 Unauthorized`.
- **Admins** sign in at `POST /api/admin/auth/login` (session) or `POST /api/admin/auth/token` (bearer token), with the same rules, Login Lockout and per-IP limits as customers, and sign out at `POST /api/auth/logout`. The same email can be both a customer and an Admin, with separate sign-ins. An Admin can only call `/api/admin/**`, and a customer can call everything else: each gets `403 Forbidden` on the other's endpoints.

With Postman: call `GET /api/auth/csrf` once and sign up with the `X-XSRF-TOKEN` header, then use `POST /api/auth/token` and the bearer token for everything else.

## Signing up

Signup is email first (see [ADR 0003](adr/0003-email-first-signup.md)):

```mermaid
sequenceDiagram
    actor customer as Customer
    participant web as Web app
    participant bank as NeoBank
    participant kafka as Kafka
    customer->>web: enters email
    web->>bank: POST /api/customers
    Note over bank: stores an event, no customer yet
    bank-->>web: 202, the same for every email
    bank->>kafka: publishes the event
    kafka->>bank: email consumer reads it
    bank->>customer: "Finish signing up" email with a link
    customer->>web: opens the link, enters name and password
    web->>bank: POST /api/customers/signup-completion
    Note over bank: checks the link, creates the customer
    bank-->>web: 201, the customer can log in
```

The diagram shows a new email address. A password reset works the same way, with its own two endpoints.

1. `POST /api/customers` with `email` returns `202 Accepted` with no body, whatever the email. A new address gets a "Finish signing up" email with a link to `{FRONTEND_BASE_URL}/signup/complete?token=...`. An address that is already a customer gets a "Someone tried to sign up with your email" notice instead, so the answer never reveals who is a customer.
2. The web app posts the token from the link to `POST /api/customers/signup-completion` with `token`, `password` (12 to 128 characters), and `fullName` (letters in any script, spaces, apostrophes, hyphens, and dots, where a dot must be followed by a space or end the name; up to 120 characters). It returns `201 Created` with the customer. The customer then logs in as usual; completing signup doesn't log in.

- The email comes from the link, never from the request, so only whoever reads that inbox can finish the signup. Until then no customer exists.
- A link works once and for 24 hours (`signup.link-ttl`). An unknown, used, or expired link gets `400 Bad Request` (`Invalid signup link`); a request that fails validation leaves the link usable.
- Asking again sends a new link; every unused link keeps working until one of them completes the signup, after which the others get `409 Conflict`.
- Emails are trimmed and lowercased with a locale-independent rule, so a Turkish system locale doesn't turn `I` into a dotless `ı`.
- The request only records the signup in the outbox, so the answer and how long it takes are the same for every email. The email is sent in the background and retried if sending fails.
- The full name appears in other customers' emails, so it can't contain line breaks, digits, links, or markup. A dot followed by a letter is refused too, so a name like `neobank.com` can't turn into a link in a mail client; `J. R. Smith` and `Martin Luther King Jr.` are fine. Names stored before this rule stay as they are.

## Failed logins

- Five failed logins on an account, each within 15 minutes of the one before, lock it for 15 minutes from the fifth (`security.lockout.max-failed-attempts`, `security.lockout.lock-duration`). While locked, even the right password is refused. Session and token logins share the count, and a successful login resets it.
- A locked account gets the same `401` as a wrong password, and unknown emails are never counted, so the answer doesn't reveal which emails have accounts. The web app should therefore show the rule as a fixed notice rather than a count of attempts left.
- Attempts are counted in Redis before the password is checked, so parallel logins can't get more guesses than the limit.
- Emails match without regard to case, but accents count: `jose@example.com` and `josé@example.com` are different customers.

## Rate limits per IP address

- Session and token logins share one limit of 20 requests per minute per IP address (`security.ip-rate-limit.login`). Signup, starting and completing alike, has its own limit of 10 requests per hour (`security.ip-rate-limit.registration`), and the two password-reset endpoints share another of 10 per hour (`security.ip-rate-limit.password-reset`). Each counter lives in Redis.
- An email address gets at most one signup email and one reset email every two minutes (`mail.cooldown`), however many addresses the requests come from. A request inside the cooldown gets the same `202` but sends nothing. A failed send frees the cooldown again, so the background retry still sends the email.
- Every request counts, successful or malformed ones too. The window starts with the first request and refused requests don't extend it.
- A request over the limit gets `429 Too Many Requests` with a `Retry-After` header (seconds until the window ends) and never reaches the password check, so it doesn't count toward the failed-login lock.
- IPv6 addresses are counted per `/64` network, since one customer usually controls a whole `/64`.
- A request rejected for a missing CSRF token (`403`) never reaches the rate limit and isn't counted.

## Sessions

- `GET /api/auth/sessions` lists the customer's cookie sessions: `id`, `userAgent` (the browser's `User-Agent` at login, up to 255 characters, or `null`), `signedInAt`, `lastActiveAt`, and `current`. The current session comes first, then the most recently active. Bearer tokens aren't sessions, so they aren't listed, and a bearer request sees no session as current.
- The `id` is a SHA-256 hash of the session id, not the id itself: the session id is the cookie value, so returning it would let script on the page read the other sessions' cookies.
- `DELETE /api/auth/sessions/{id}` ends one session and returns `204`; an id that isn't one of the customer's sessions gets `404`. Ending the current session works like logging out and clears the cookie.
- `DELETE /api/auth/sessions` ends every session except the current one. From a bearer request it ends all of them.
- A customer has at most five sessions (`security.session.max-per-customer`). A login over the limit ends the least recently active session; it doesn't refuse the login, so a stolen session can't lock the owner out. Logins at the same moment can each add one session over the limit; the next login trims the list back to five.

## Changing the password

`PUT /api/customers/me/password` with `currentPassword` and `newPassword` returns `204`.

- The new password follows the signup rules (12 to 128 characters) and must differ from the current one, otherwise `400`.
- A wrong current password gets `400` and counts as a failed login, so a stolen session can't be used to guess the password. Once the account is locked, the change gets `429 Too Many Requests` even with the right password, with a `Retry-After` header (seconds until the lock ends); the customer stays signed in. Login sends no such header, so it can't reveal which emails are customers, but here the caller is already signed in.
- A successful change resets the failed-login count, ends every other session, and moves the current session to a new id. From a bearer request it ends every session.
- Bearer tokens issued before the change stop working at once, including the token that made the change; a bearer client asks for a new token with the new password.
- How it works: each customer has a password version in the database, raised in the same transaction as every change. A session and a token carry the version from their login, and a request whose version is behind gets `401` (the session is ended). Logins read the version before checking the password, so a login racing a change ends up behind too. Sessions and tokens from before versions existed count as version 0.
- Ending a single bearer token, for example at logout, needs refresh tokens or a deny list, which aren't built yet.
- The customer gets a "Your password was changed" email, recorded in the same transaction as the change and sent in the background. A failed send doesn't affect the change and is retried.

## Forgotten passwords

1. `POST /api/auth/password-reset-requests` with `email` returns `202 Accepted` with no body, whatever the email. The request only records it, like signup. Only an existing customer gets a "Reset your NeoBank password" email with a link to `{FRONTEND_BASE_URL}/reset-password?token=...`.
2. The web app posts the token to `POST /api/auth/password-reset` with `token` and `newPassword`. It returns `204 No Content`.

- A link works once and for 30 minutes (`password-reset.link-ttl`). It also stops working as soon as the password changes in any other way, by a change or another reset, since it carries the password version from when it was sent. A link that doesn't work gets `400 Bad Request` (`Invalid reset link`); a request that fails validation leaves it usable.
- A reset ends every session and every bearer token, clears the failed-login lock, and sends the "Your password was changed" email. The new password may be the same as the old one, since the customer doesn't know it.
