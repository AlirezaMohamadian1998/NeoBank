# NeoBank

## Project conventions

The conventions this codebase follows. Where a general style guide or tool suggests otherwise, this list and the existing code win, and these choices aren't flagged in reviews.

- **Lombok is allowed.** The codebase already uses it (entities, controllers, mappers). Keep using it in new code the way the surrounding code does.
- **Transactions stay as they are.** Use `@Transactional` on methods, not `readOnly = true` on the class. `LedgerPostingService`, `IdempotencyService` and `CardDailySpendService` are `@Transactional(propagation = MANDATORY)` on the class so they always join the caller's transaction. Never change that.
- **Group ID is `com.neobank`** and the version stays `0.0.1-SNAPSHOT`. No semantic-version bumps per change.
- **README is updated once per PR**, at its final docs step, not per version or per step.
- **No CI/CD config** unless asked.
- **Integration tests use `MockMvc`**, not `RestTestClient`.
- **Jackson 3 `ObjectMapper` is fine** where it's already injected; don't switch to `JsonMapper` just for the rule.
- **HTTP clients use `RestClient` directly**, like `OpenExchangeRatesClient`; no `@HttpExchange` interfaces.
- **Check constraints are prefixed `chk_`**, not `ck_`.
- **Request records are named by operation** (`DepositRequest`, `CreditAccountRepaymentRequest`), not `<Resource>CreateRequest`.
- **Packages are by feature** (`account`, `card/credit`, `creditaccount`, ...), not by layer. A new feature gets its own package.
- **Base path is `/api/...`**, not `/api/v1/...`.
- **No framework-independent domain layer and no service interfaces.** JPA entities carry their own domain logic; services are plain classes.
- **Tests use descriptive method names** (`repaymentOverTheOutstandingBalanceIsRejected`) without `@DisplayName` or Given/When/Then comments. No coverage target: add tests that are valuable, not tests that just raise coverage.
- **Auditing is timestamps only**, from the `Clock` bean. No `createdBy`/`updatedBy` or `AuditorAware`.
- **A POST that creates something returns 201 without a `Location` header.** A POST that acts on something that exists (freeze, unfreeze, close, release) returns 200, and so do `POST /api/auth/token` and an FX rate lock. Starting signup and requesting a password reset return 202 with no body, the same for every email.
- **Indexes are prefixed `idx_`**, not `ix_`.
- **Auth has two filter chains:** cookie sessions in Redis with SPA-style CSRF for the web app, and a stateless bearer JWT for requests with an `Authorization: Bearer` header (issued by `POST /api/auth/token`). No refresh tokens, CORS or `@PreAuthorize`. Controllers take the customer email from `Principal`, and ownership is checked in queries by that email.
- **Admins sign in separately** (`/api/admin/auth/login` and `/api/admin/auth/token`) and their principal is `admin:<email>` with `ROLE_ADMIN`. `/api/admin/**` and `/actuator/info` need `ROLE_ADMIN`, `/actuator/health` is public; every other authenticated endpoint needs "not `ROLE_ADMIN`", so Customers stay role-less. Access is decided in `SecurityConfig` by path, still without `@PreAuthorize`.
- **`@Version` is internal.** Responses don't return it and requests don't send it. Version conflicts are retried with `@Retryable`, not returned to the client as 409.
- **Test methods are camelCase sentences** (`repaymentOverTheOutstandingBalanceIsRejected`), not `method_condition_expected`.
- **Entities use the default identity `equals`/`hashCode`.** Don't add id-based or natural-key equality unless a real bug needs it.
