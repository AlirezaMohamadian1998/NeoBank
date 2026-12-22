package com.neobank.neobank.openapi;

import com.neobank.neobank.idempotency.IdempotencyProperties;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MapSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.math.BigDecimal;
import java.util.List;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "NeoBank API",
                version = "0.0.1-SNAPSHOT",
                description = """
                        A retail bank: Deposit Accounts, debit and credit cards, card payments, loans, savings and FX.

                        **Signing in.** API clients get a bearer token from `POST /api/auth/token` and send it as \
                        `Authorization: Bearer <token>`; a token is valid for ${security.jwt.access-token-ttl}. The web app signs in with \
                        `POST /api/auth/login`, which sets the `NEOBANK_SESSION` cookie. Requests with the cookie that \
                        change data also need an `X-XSRF-TOKEN` header with the value of the `XSRF-TOKEN` cookie, which \
                        `GET /api/auth/csrf` sets.

                        **Errors** are `application/problem+json` bodies; see the `ProblemDetail` schema.

                        **Retries.** Requests that take an `Idempotency-Key` header are applied once, however often \
                        they are sent with the same key.

                        **Request ids.** Every response has an `X-Request-Id` header that identifies the request in the \
                        server's logs. A request can send its own (up to 64 letters, digits and dashes); any other value is replaced.

                        **Lists** are paged with `page` (from 0), `size` and `sort` (`property,ASC|DESC`).
                        """
        ),
        security = {@SecurityRequirement(name = "bearer"), @SecurityRequirement(name = "session")},
        tags = {
                @Tag(name = "Authentication", description = "Sign in with a session or a bearer token, sign out, reset a forgotten password and manage active sessions."),
                @Tag(name = "Customers", description = "Signup, the signed-in customer's profile and password change."),
                @Tag(name = "Deposit Accounts", description = "Open, list, freeze, unfreeze and close Current and Savings Accounts, and deposit, withdraw and transfer money."),
                @Tag(name = "Debit Cards", description = "Issue debit cards on a Current Account, change their status and spending limits."),
                @Tag(name = "Credit Accounts", description = "Credit Accounts and their balance, Credit Limit, repayments, payouts, payoff quotes, closing, transactions and Credit Statements."),
                @Tag(name = "Credit Cards", description = "Credit card terms, cards, lifecycle (activate, freeze, block, close), spending limits and replacement."),
                @Tag(name = "Card Payments", description = "Purchases with a card, Authorizations a merchant captures or releases, and refunds to the cardholder."),
                @Tag(name = "Loans", description = "The customer's Loans: follow their Installments, repay, and pay them off. Apply for one under Applications."),
                @Tag(name = "Applications", description = "Apply for a Loan, a credit card or a higher Credit Limit, and follow the Applications an Admin decides."),
                @Tag(name = "Savings", description = "The Interest Rate Schedules that Savings Accounts earn."),
                @Tag(name = "FX", description = "Lock an exchange rate for a short time, to use in a cross-currency deposit, withdrawal, transfer, repayment, payout or closing."),
                @Tag(name = "Transactions", description = "Transaction history across the customer's accounts, and the detail of one transaction."),
                @Tag(name = "Inbox", description = "The customer's in-app Notifications: money movements, Credit Statements, Failed Collections and Payment Reminders.")
        }
)
@SecurityScheme(
        name = "bearer",
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "A token from `POST /api/auth/token`, valid for ${security.jwt.access-token-ttl}."
)
@SecurityScheme(
        name = "session",
        type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.COOKIE,
        paramName = "NEOBANK_SESSION",
        description = "The session cookie `POST /api/auth/login` sets. The browser sends it by itself; Swagger UI can't set it "
                + "from the Authorize dialog, so sign in with the login endpoint instead."
)
public class OpenApiConfig {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    @Bean
    public OpenApiCustomizer sharedApiDocs(
            @Value("${spring.data.web.pageable.max-page-size}") int maxPageSize,
            IdempotencyProperties idempotencyProperties,
            Environment environment
    ) {
        return openApi -> {
            openApi.getComponents().addSchemas("ProblemDetail", problemDetailSchema());
            // springdoc fills ${...} in info and operations, but not in security scheme descriptions
            openApi.getComponents().getSecuritySchemes().values()
                    .forEach(scheme -> scheme.setDescription(environment.resolvePlaceholders(scheme.getDescription())));
            // Spring Security's logout filter serves this path, so springdoc can't find it in a controller
            openApi.getPaths().addPathItem("/api/auth/logout", new PathItem().post(new Operation()
                    .operationId("logout")
                    .addTagsItem("Authentication")
                    .summary("Sign out of the session")
                    .description("Ends the current session and clears its cookie. A bearer token can't be signed out; it expires.")
                    .security(List.of())
                    .responses(new ApiResponses().addApiResponse("204", new ApiResponse().description("Signed out.")))));

            openApi.getPaths().forEach((path, pathItem) -> pathItem.readOperationsMap().forEach((method, operation) -> {
                List<Parameter> parameters = operation.getParameters() == null ? List.of() : operation.getParameters();
                ApiResponses responses = operation.getResponses();
                boolean changesData = method != PathItem.HttpMethod.GET;
                boolean idempotent = parameters.stream().anyMatch(parameter -> IDEMPOTENCY_KEY.equals(parameter.getName()));

                for (Parameter parameter : parameters) {
                    if (IDEMPOTENCY_KEY.equals(parameter.getName())) {
                        parameter.description(("A key you create for this request: 32 lowercase hex characters, such as a UUID "
                                + "without dashes. Sending the same key with the same body again, for at least %d hours, "
                                + "returns the first result instead of repeating the request.")
                                .formatted(idempotencyProperties.retention().toHours()));
                        parameter.schema(new StringSchema().pattern("^[a-f0-9]{32}$"));
                        parameter.example("0f8fad5bd9cb469fa16570867728950e");
                    }
                    if ("query".equals(parameter.getIn()) && "size".equals(parameter.getName()) && parameter.getSchema() != null) {
                        parameter.getSchema().setMaximum(BigDecimal.valueOf(maxPageSize));
                    }
                }

                // springdoc gives a declared error the success body of the return type; errors are Problem Details
                responses.forEach((code, response) -> {
                    if (code.startsWith("4") || code.startsWith("5")) {
                        response.setContent(problemContent());
                    }
                });

                if (operation.getRequestBody() != null || !parameters.isEmpty()) {
                    responses.putIfAbsent("400", problem("The body or a parameter is invalid. For field errors, `errors` maps each field to its message."));
                }
                if (operation.getSecurity() == null || !operation.getSecurity().isEmpty()) {
                    responses.putIfAbsent("401", new ApiResponse().description("Not signed in: no valid session cookie or bearer token. No body."));
                }
                // /api/auth/token is served by the bearer chain, which has no CSRF check
                if (changesData && !path.equals("/api/auth/token")) {
                    responses.putIfAbsent("403", new ApiResponse().description(
                            "Session cookie requests only: the `X-XSRF-TOKEN` header is missing or doesn't match the `XSRF-TOKEN` cookie."));
                }
                if (idempotent) {
                    responses.putIfAbsent("409", problem("The `Idempotency-Key` was already used with a different body."));
                }
                responses.putIfAbsent("500", problem("An unexpected error occurred."));
                if (changesData) {
                    responses.putIfAbsent("503", problem(
                            "Another request on the same data is in progress. Retry after the `Retry-After` seconds"
                                    + (idempotent ? ", with the same `Idempotency-Key`." : "."))
                            .addHeaderObject("Retry-After", retryAfterHeader()));
                }
            }));
        };
    }

    private static Schema<?> problemDetailSchema() {
        return new ObjectSchema()
                .description("An error, as RFC 9457 Problem Details.")
                .addProperty("type", new StringSchema().format("uri").example("about:blank"))
                .addProperty("title", new StringSchema().description("A short summary of the error kind.").example("Validation failed"))
                .addProperty("status", new IntegerSchema().description("The HTTP status code.").example(400))
                .addProperty("detail", new StringSchema().description("What went wrong in this request.").example("Validation failed for one or more fields."))
                .addProperty("instance", new StringSchema().format("uri").description("The request path.").example("/api/accounts"))
                .addProperty("errors", new MapSchema()
                        .description("Validation errors only: each invalid field or parameter and its message.")
                        .additionalProperties(new StringSchema()));
    }

    private static ApiResponse problem(String description) {
        return new ApiResponse().description(description).content(problemContent());
    }

    private static Content problemContent() {
        return new Content().addMediaType(
                org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/ProblemDetail"))
        );
    }

    private static Header retryAfterHeader() {
        return new Header().description("Seconds to wait before retrying.").schema(new IntegerSchema());
    }
}
