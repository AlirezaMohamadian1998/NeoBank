package com.neobank.neobank.openapi;

import com.neobank.neobank.shared.TestContainerConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(TestContainerConfiguration.class)
class OpenApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void apiDocsRenderAnonymously() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.paths['/api/auth/token'].post").exists());
    }

    @Test
    void apiDocsAcceptABearerTokenOrTheSessionCookie() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearer.type").value("http"))
                .andExpect(jsonPath("$.components.securitySchemes.bearer.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.securitySchemes.session.in").value("cookie"))
                .andExpect(jsonPath("$.components.securitySchemes.session.name").value("NEOBANK_SESSION"))
                .andExpect(jsonPath("$.security[0].bearer").exists())
                .andExpect(jsonPath("$.security[1].session").exists());
    }

    @Test
    void tokenLifetimeComesFromConfig() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.description").value(containsString("a token is valid for 15m.")))
                .andExpect(jsonPath("$.components.securitySchemes.bearer.description").value(containsString("valid for 15m.")));
    }

    @Test
    void publicEndpointsNeedNoSignIn() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/password-reset-requests'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/auth/password-reset-requests'].post.responses['401']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/customers/me'].get.security").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/customers/me'].get.responses['401']").exists());
    }

    @Test
    void sharedErrorsUseTheProblemDetailSchema() throws Exception {
        String deposit = "$.paths['/api/accounts/{accountNumber}/deposits'].post.responses";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.ProblemDetail.properties.errors").exists())
                .andExpect(jsonPath(deposit + "['400'].content['application/problem+json'].schema.$ref")
                        .value("#/components/schemas/ProblemDetail"))
                .andExpect(jsonPath(deposit + "['403']").exists())
                .andExpect(jsonPath(deposit + "['500']").exists())
                .andExpect(jsonPath(deposit + "['503'].headers['Retry-After']").exists());
    }

    @Test
    void tokenRequestsHaveNoCsrfError() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/token'].post.responses['403']").doesNotExist());
    }

    @Test
    void idempotencyKeyIsDocumented() throws Exception {
        String deposit = "$.paths['/api/accounts/{accountNumber}/deposits'].post";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(deposit + ".parameters[?(@.name == 'Idempotency-Key')].schema.pattern")
                        .value("^[a-f0-9]{32}$"))
                .andExpect(jsonPath(deposit + ".parameters[?(@.name == 'Idempotency-Key')].description").isNotEmpty())
                .andExpect(jsonPath(deposit + ".responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/accounts'].post.responses['409']").doesNotExist());
    }

    @Test
    void pageSizeShowsTheMaximum() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/loans'].get.parameters[?(@.name == 'size')].schema.maximum").value(100));
    }

    @Test
    void endpointsAreGroupedByDomainArea() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/loans'].get.tags[0]").value("Loans"))
                .andExpect(jsonPath("$.tags[?(@.name == 'Credit Accounts')].description").isNotEmpty())
                .andExpect(jsonPath("$.tags[?(@.name == 'Loans')].description").isNotEmpty());
    }

    @Test
    void pagingAndFilterFieldsAreSeparateQueryParameters() throws Exception {
        String history = "$.paths['/api/transactions'].get.parameters";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(history + "[?(@.name == 'page')].in").value("query"))
                .andExpect(jsonPath(history + "[?(@.name == 'accountNumber')].in").value("query"))
                .andExpect(jsonPath(history + "[?(@.name == 'pageable')]").isEmpty())
                .andExpect(jsonPath(history + "[?(@.name == 'filter')]").isEmpty());
    }

    @Test
    void cardListStatusFilterIsARepeatableQueryParameter() throws Exception {
        String debitCards = "$.paths['/api/debit-cards'].get.parameters[?(@.name == 'status')]";
        String creditCards = "$.paths['/api/credit-cards'].get.parameters[?(@.name == 'status')]";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(debitCards + ".in").value("query"))
                .andExpect(jsonPath(debitCards + ".schema.type").value("array"))
                .andExpect(jsonPath(creditCards + ".in").value("query"))
                .andExpect(jsonPath(creditCards + ".schema.type").value("array"));
    }

    @Test
    void loanPreviewTakesItsValuesAsRequiredQueryParameters() throws Exception {
        String preview = "$.paths['/api/loans/preview'].get.parameters";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(preview + "[*].name").value(containsInAnyOrder("currency", "principal", "termMonths")))
                .andExpect(jsonPath(preview + "[*].in").value(everyItem(is("query"))))
                .andExpect(jsonPath(preview + "[*].required").value(everyItem(is(true))));
    }

    @Test
    void csrfEndpointTakesNoParameters() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/auth/csrf'].get.parameters").doesNotExist());
    }

    @Test
    void authenticationEndpointsAreDocumented() throws Exception {
        String token = "$.paths['/api/auth/token'].post";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(token + ".summary").value("Get a bearer token"))
                .andExpect(jsonPath(token + ".description").value(containsString("valid for 15m")))
                .andExpect(jsonPath("$.components.schemas.LoginResponse.properties.expiresIn.description").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/auth/login'].post.responses['204']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/logout'].post.responses['204']").exists())
                .andExpect(jsonPath("$.paths['/api/auth/sessions/{id}'].delete.responses['404']").exists());
    }

    @Test
    void declaredErrorsAreProblemDetailsNotTheSuccessBody() throws Exception {
        String token = "$.paths['/api/auth/token'].post.responses";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(token + "['200'].content['application/json'].schema.$ref")
                        .value("#/components/schemas/LoginResponse"))
                .andExpect(jsonPath(token + "['401'].content['application/problem+json'].schema.$ref")
                        .value("#/components/schemas/ProblemDetail"))
                .andExpect(jsonPath(token + "['401'].content['application/json']").doesNotExist())
                .andExpect(jsonPath(token + "['429'].headers['Retry-After']").exists());
    }

    @Test
    void customerEndpointsAreDocumented() throws Exception {
        String completion = "$.paths['/api/customers/signup-completion'].post";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(completion + ".summary").value("Finish Signup with a Signup Link"))
                .andExpect(jsonPath(completion + ".responses['201'].content['application/json'].schema.$ref")
                        .value("#/components/schemas/CustomerResponse"))
                .andExpect(jsonPath(completion + ".responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/customers'].post.description").value(containsString("valid for 24h")))
                .andExpect(jsonPath("$.components.schemas.CompleteSignupRequest.properties.fullName.description").isNotEmpty());
    }

    @Test
    void ipRateLimitsAndTheChangePasswordLockoutSendRetryAfter() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/customers'].post.responses['429'].headers['Retry-After']").exists())
                .andExpect(jsonPath("$.paths['/api/customers/me/password'].put.responses['429'].headers['Retry-After']").exists());
    }

    @Test
    void depositAccountEndpointsAreDocumented() throws Exception {
        String close = "$.paths['/api/accounts/{accountNumber}/close'].post";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(close + ".summary").value("Close a Deposit Account"))
                .andExpect(jsonPath(close + ".responses['404']").exists())
                .andExpect(jsonPath(close + ".parameters[?(@.name == 'accountNumber')].description").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/accounts/{accountNumber}/deposits'].post.responses['201']").exists())
                .andExpect(jsonPath("$.components.schemas.AccountResponse.properties.availableBalance.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.AccountResponse.properties.closedAt.description").value(containsString("left out until")))
                .andExpect(jsonPath("$.components.schemas.AccountType.description").value(containsString("`SAVINGS`")));
    }

    @Test
    void debitCardEndpointsAreDocumented() throws Exception {
        String status = "$.paths['/api/debit-cards/{cardReference}/status/{status}'].patch";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(status + ".summary").value("Change a debit card's status"))
                .andExpect(jsonPath(status + ".description").value(containsString("`BLOCKED`")))
                .andExpect(jsonPath(status + ".responses['409']").exists())
                .andExpect(jsonPath("$.components.schemas.CardStatus.description").value(containsString("lost or stolen")))
                .andExpect(jsonPath("$.components.schemas.DebitCardRetrieveResponse.properties.expirationYearMonth.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.CardSpendingLimitsResponse.properties.spentToday.description").isNotEmpty());
    }

    @Test
    void creditAccountEndpointsAreDocumented() throws Exception {
        String accounts = "$.paths['/api/credit-accounts/{accountNumber}";
        String getAccount = accounts + "'].get";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/credit-accounts'].get.tags[0]").value("Credit Accounts"))
                .andExpect(jsonPath("$.paths['/api/credit-accounts'].get.summary").value("List the customer's Credit Accounts"))
                .andExpect(jsonPath("$.paths['/api/credit-accounts'].get.parameters[?(@.name == 'size')].schema.maximum").value(100))
                .andExpect(jsonPath(getAccount + ".summary").value("Get a Credit Account"))
                .andExpect(jsonPath(getAccount + ".responses['404']").exists())
                .andExpect(jsonPath(getAccount + ".parameters[?(@.name == 'accountNumber')].schema.pattern").value("\\d{14}"))
                .andExpect(jsonPath(accounts + "/credit-limit'].put.summary").value("Lower a Credit Account's Credit Limit"))
                .andExpect(jsonPath(accounts + "/credit-limit'].put.parameters[?(@.name == 'accountNumber')].schema.pattern").value("\\d{14}"))
                .andExpect(jsonPath(accounts + "/repayments'].post.responses['201']").exists())
                .andExpect(jsonPath(accounts + "/payouts'].post.responses['201']").exists())
                .andExpect(jsonPath(accounts + "/payoff-quotes'].post.description").value(containsString("end of the day")))
                .andExpect(jsonPath(accounts + "/close'].post.summary").value("Pay off and close the Credit Account"))
                .andExpect(jsonPath(accounts + "/close'].post.responses['409']").exists())
                .andExpect(jsonPath(accounts + "/transactions'].get.parameters[?(@.name == 'dateFrom')].description").isNotEmpty())
                .andExpect(jsonPath(accounts + "/transactions'].get.parameters[?(@.name == 'dateRangeValid')]").isEmpty())
                .andExpect(jsonPath(accounts + "/statements'].get.summary").value("List a Credit Account's statements"))
                .andExpect(jsonPath(accounts + "/statements/{statementReference}']").doesNotExist())
                .andExpect(jsonPath(accounts + "/statements/{statementReference}/lines']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/credit-statements/{statementReference}'].get.summary").value("Get a Credit Statement"))
                .andExpect(jsonPath("$.paths['/api/credit-statements/{statementReference}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/credit-statements/{statementReference}'].get.parameters[?(@.name == 'statementReference')].schema.pattern").value("[a-f0-9]{32}"))
                .andExpect(jsonPath("$.paths['/api/credit-statements/{statementReference}/lines'].get.summary").value("List a statement's lines"))
                .andExpect(jsonPath("$.paths['/api/credit-statements/{statementReference}/lines'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/credit-statements/{statementReference}/lines'].get.parameters[?(@.name == 'statementReference')].schema.pattern").value("[a-f0-9]{32}"))
                .andExpect(jsonPath("$.components.schemas.CreditAccountResponse.properties.closedAt.description").value(containsString("left out until")))
                .andExpect(jsonPath("$.components.schemas.CreditAccountResponse.properties.closed").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CreditAccountResponse.properties.nextStatementDate.description").value(containsString("Left out")))
                .andExpect(jsonPath("$.components.schemas.CreditAccountCardResponse.properties.cardReference.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.CreditLimitReductionRequest.properties.creditLimit.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.CreditAccountRepaymentResponse.properties.creditAccountNumber.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.CreditAccountPayoutResponse.properties.creditAccountNumber.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.PayoffQuoteResponse.properties.payoffAmount.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.PayoffQuoteResponse.properties.creditAccountNumber.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.CreditStatementResponse.properties.minimumPayment.description").isNotEmpty());
    }

    @Test
    void creditCardEndpointsAreDocumented() throws Exception {
        String cards = "$.paths['/api/credit-cards/{cardReference}";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(cards + "/repayments']").doesNotExist())
                .andExpect(jsonPath(cards + "/payouts']").doesNotExist())
                .andExpect(jsonPath(cards + "/payoff-quotes']").doesNotExist())
                .andExpect(jsonPath(cards + "/close']").doesNotExist())
                .andExpect(jsonPath(cards + "/credit-limit']").doesNotExist())
                .andExpect(jsonPath(cards + "/credit-limit-increases']").doesNotExist())
                .andExpect(jsonPath(cards + "/transactions']").doesNotExist())
                .andExpect(jsonPath(cards + "/statements']").doesNotExist())
                .andExpect(jsonPath(cards + "/statements/{statementReference}']").doesNotExist())
                .andExpect(jsonPath(cards + "/statements/{statementReference}/lines']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/credit-cards/terms'].get.description").value(containsString("Admin approving the card may change")))
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.creditAccountNumber.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.spendingLimits.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.creditLimit").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.balance").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.availableCredit").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.annualInterestRate").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.nextStatementDate").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.CreditCardRetrieveResponse.properties.currency").doesNotExist());
    }

    @Test
    void cardPaymentEndpointsAreDocumented() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/cards/{cardReference}/payments'].post.summary").value("Pay with a card"))
                .andExpect(jsonPath("$.paths['/api/cards/{cardReference}/payments'].post.description").value(containsString("7d")))
                .andExpect(jsonPath("$.paths['/api/accounts/{merchantAccountNumber}/card-refunds/{purchaseReference}'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/cards/{cardReference}/transactions'].get.parameters[?(@.name == 'dateRangeValid')]").isEmpty())
                .andExpect(jsonPath("$.paths['/api/card-authorizations/{authorizationReference}'].get.summary").value("Get an Authorization"))
                .andExpect(jsonPath("$.paths['/api/card-authorizations/{authorizationReference}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.components.schemas.CardAuthorizationListItem.oneOf.length()").value(2))
                .andExpect(jsonPath("$.components.schemas.CardAuthorizationStatus.description").value(containsString("EXPIRED")));
    }

    @Test
    void loanEndpointsAreDocumented() throws Exception {
        String loan = "$.paths['/api/loans/{loanReference}";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/loans'].post").doesNotExist())
                .andExpect(jsonPath(loan + "/payoff'].post.responses['409']").exists())
                .andExpect(jsonPath(loan + "/installments'].get.description").value(containsString("after 5 days")))
                .andExpect(jsonPath("$.components.schemas.LoanPayoffQuoteResponse.properties.payoffAmount.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.LoanInstallmentStatus.description").value(containsString("OVERDUE")));
    }

    @Test
    void applicationEndpointsAreDocumented() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/loan-applications'].post.summary").value("Apply for a Loan"))
                .andExpect(jsonPath("$.paths['/api/loan-applications'].post.description").value(containsString("expires after 30d")))
                .andExpect(jsonPath("$.paths['/api/loan-applications'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/applications'].get.tags[0]").value("Applications"))
                .andExpect(jsonPath("$.paths['/api/applications/{applicationReference}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.components.schemas.ApplicationStatus.description").value(containsString("EXPIRED")))
                .andExpect(jsonPath("$.components.schemas.LoanApplicationDetails.properties.annualInterestRate.description").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/credit-card-applications'].post.summary").value("Apply for a credit card"))
                .andExpect(jsonPath("$.paths['/api/credit-card-applications'].post.tags[0]").value("Applications"))
                .andExpect(jsonPath("$.paths['/api/applications/{applicationReference}/cancel'].post.summary").value("Cancel an Application"))
                .andExpect(jsonPath("$.paths['/api/applications/{applicationReference}/cancel'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/admin/applications'].get.tags[0]").value("Admin applications"))
                .andExpect(jsonPath("$.paths['/api/admin/applications'].get.description").value(containsString("oldest first")))
                .andExpect(jsonPath("$.paths['/api/admin/applications/{applicationReference}'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/admin/applications/{applicationReference}/decline'].post.summary").value("Decline an Application"))
                .andExpect(jsonPath("$.components.schemas.ApplicationDeclineRequest.properties.reason.maxLength").value(500))
                .andExpect(jsonPath("$.paths['/api/admin/applications/{applicationReference}/approve'].post.summary").value("Approve an Application"))
                .andExpect(jsonPath("$.paths['/api/admin/applications/{applicationReference}/approve'].post.requestBody.required").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/credit-cards'].post").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/credit-cards/{cardReference}/replacement'].post.summary").value("Replace a blocked or closed credit card"))
                .andExpect(jsonPath("$.paths['/api/credit-cards/{cardReference}/replacement'].post.responses['409']").exists())
                .andExpect(jsonPath("$.components.schemas.ApplicationApprovalRequest.properties.creditLimit.description").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/admin/customers/{customerReference}/credit-history'].get.summary").value("Show a customer's Credit History"))
                .andExpect(jsonPath("$.paths['/api/admin/customers/{customerReference}/credit-history'].get.tags[0]").value("Admin customers"))
                .andExpect(jsonPath("$.paths['/api/admin/customers/{customerReference}/credit-history'].get.responses['404']").exists())
                .andExpect(jsonPath("$.components.schemas.LoanCreditHistoryResponse.properties.daysPastDue.description").value(containsString("left out")))
                .andExpect(jsonPath("$.paths['/api/admin/customers/{customerReference}/cash-flow'].get.summary").value("Show a customer's cash flow"))
                .andExpect(jsonPath("$.paths['/api/admin/customers/{customerReference}/cash-flow'].get.description").value(containsString("own Deposit Accounts are left out")))
                .andExpect(jsonPath("$.components.schemas.MonthlyCashFlowResponse.properties.month.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.LoanInstallmentResponse.properties.paidOn.description").value(containsString("left out")))
                .andExpect(jsonPath("$.components.schemas.StatementPaymentOutcome.description").value(containsString("`MISSED`")))
                .andExpect(jsonPath("$.paths['/api/loan-applications'].post.description").value(containsString("6 to 60 months")))
                .andExpect(jsonPath("$.components.schemas.AdminApplicationResponse.properties.suggestedCreditLimit.description").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/credit-accounts/{accountNumber}/credit-limit-increases'].post.summary").value("Apply for a higher Credit Limit"))
                .andExpect(jsonPath("$.paths['/api/credit-accounts/{accountNumber}/credit-limit-increases'].post.parameters[?(@.name == 'accountNumber')].schema.pattern").value("\\d{14}"))
                .andExpect(jsonPath("$.paths['/api/credit-accounts/{accountNumber}/credit-limit-increases'].post.responses['404']").exists())
                .andExpect(jsonPath("$.components.schemas.CreditCardApplicationDetails.properties.cardReference.description").value(containsString("left out")))
                .andExpect(jsonPath("$.components.schemas.CreditLimitIncreaseDetails.properties.approvedCreditLimit.description").value(containsString("left out")));
    }

    @Test
    void savingsEndpointsAreDocumented() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/savings/interest-rates'].get.summary").value("List the Savings Interest rates in force"))
                .andExpect(jsonPath("$.components.schemas.InterestTierResponse.properties.annualRate.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.SavingsInterestResponse.properties.accruedInterest.description").isNotEmpty());
    }

    @Test
    void fxEndpointsAreDocumented() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/fx/rate-locks'].post.summary").value("Lock an FX rate"))
                .andExpect(jsonPath("$.paths['/api/fx/rate-locks'].post.description").value(containsString("5m")))
                .andExpect(jsonPath("$.paths['/api/fx/rate-locks'].post.responses['503'].headers").doesNotExist())
                .andExpect(jsonPath("$.components.schemas.FxRateLockResponse.properties.rates.example.EUR").exists());
    }

    @Test
    void transactionEndpointsAreDocumented() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/transactions'].get.summary").value("List transaction history"))
                .andExpect(jsonPath("$.paths['/api/transactions'].get.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/transactions'].get.parameters[?(@.name == 'appliedMin')].description").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/transactions'].get.parameters[?(@.name == 'amountRangeValid')]").isEmpty())
                .andExpect(jsonPath("$.paths['/api/transactions/{transactionReference}'].get.summary").value("Get a transaction"))
                .andExpect(jsonPath("$.components.schemas.TransactionDetailResponse.oneOf.length()").value(11))
                .andExpect(jsonPath("$.components.schemas.CardPurchaseDetail.properties.note.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.TransactionType.description").value(containsString("LOAN_PENALTY_INTEREST")));
    }

    @Test
    void adminCreditAccountEndpointsAreDocumented() throws Exception {
        String base = "$.paths['/api/admin/customers/{customerReference}";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(base + "/credit-accounts'].get.tags[0]").value("Admin customers"))
                .andExpect(jsonPath(base + "/credit-accounts'].get.summary").value("List a customer's Credit Accounts"))
                .andExpect(jsonPath(base + "/credit-accounts/{accountNumber}'].get.summary").value("Get one of a customer's Credit Accounts"))
                .andExpect(jsonPath(base + "/credit-accounts/{accountNumber}'].get.responses['404']").exists())
                .andExpect(jsonPath(base + "/credit-accounts/{accountNumber}'].get.parameters[?(@.name == 'accountNumber')].schema.pattern").value("\\d{14}"))
                .andExpect(jsonPath(base + "/credit-accounts/{accountNumber}/statements'].get.summary").value("List a Credit Account's statements"))
                .andExpect(jsonPath(base + "/credit-accounts/{accountNumber}/statements'].get.parameters[?(@.name == 'accountNumber')].schema.pattern").value("\\d{14}"))
                .andExpect(jsonPath(base + "/credit-statements/{statementReference}'].get.summary").value("Get a Credit Statement"))
                .andExpect(jsonPath(base + "/credit-statements/{statementReference}'].get.responses['404']").exists())
                .andExpect(jsonPath(base + "/credit-statements/{statementReference}/lines'].get.summary").value("List a statement's lines"))
                .andExpect(jsonPath(base + "/credit-statements/{statementReference}/lines'].get.responses['404']").exists())
                .andExpect(jsonPath(base + "/credit-cards/{cardReference}/statements']").doesNotExist())
                .andExpect(jsonPath(base + "/credit-cards/{cardReference}/statements/{statementReference}']").doesNotExist())
                .andExpect(jsonPath(base + "/credit-cards/{cardReference}/statements/{statementReference}/lines']").doesNotExist());
    }

    @Test
    void auditTargetTypeDocumentsCreditAccount() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.AuditTargetType.description").value(containsString("`CREDIT_ACCOUNT`")));
    }

    @Test
    void adminJobEndpointsAreDocumented() throws Exception {
        String runs = "$.paths['/api/admin/jobs/{job}/runs'].get";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/admin/jobs'].get.summary").value("List the scheduled jobs"))
                .andExpect(jsonPath("$.paths['/api/admin/jobs'].get.tags[0]").value("Admin operations"))
                .andExpect(jsonPath(runs + ".description").value(containsString("Runs are kept for 90d")))
                .andExpect(jsonPath(runs + ".responses['400'].description").value("An unknown job."))
                .andExpect(jsonPath("$.components.schemas.ScheduledJob.description").value(containsString("LOAN_COLLECTIONS")))
                .andExpect(jsonPath("$.components.schemas.JobRunOutcome.description").value(containsString("INTERRUPTED")))
                .andExpect(jsonPath("$.components.schemas.JobRunResponse.properties.failedItems.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.ScheduledJobResponse.properties.overdue.description").isNotEmpty());
    }

    @Test
    void adminOutboxEndpointsAreDocumented() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/admin/outbox'].get.summary").value("Show the events waiting to be sent"))
                .andExpect(jsonPath("$.paths['/api/admin/outbox'].get.tags[0]").value("Admin operations"))
                .andExpect(jsonPath("$.paths['/api/admin/dead-letters'].get.summary").value("Count the Dead Letters"))
                .andExpect(jsonPath("$.paths['/api/admin/dead-letters'].get.responses['503'].description").value("Kafka didn't answer."))
                .andExpect(jsonPath("$.paths['/api/admin/dead-letters/retry'].post.summary").value("Retry the Dead Letters"))
                .andExpect(jsonPath("$.paths['/api/admin/dead-letters/retry'].post.responses['503'].description").value(containsString("The Dead Letters are kept")))
                .andExpect(jsonPath("$.components.schemas.DeadLettersRetryResponse.properties.retriedEvents.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.OutboxStatusResponse.properties.oldestPendingAt.description").isNotEmpty())
                .andExpect(jsonPath("$.components.schemas.DeadLettersResponse.properties.topics.description").isNotEmpty())
                .andExpect(jsonPath("$.tags[?(@.name == 'Admin operations')].description").isNotEmpty());
    }

    @Test
    void inboxEndpointsAreDocumented() throws Exception {
        String notifications = "$.paths['/api/customers/me/notifications']";

        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags[?(@.name == 'Inbox')].description").isNotEmpty())
                .andExpect(jsonPath(notifications + ".get.tags[0]").value("Inbox"))
                .andExpect(jsonPath(notifications + ".get.parameters[?(@.name == 'unread')].in").value("query"))
                .andExpect(jsonPath(notifications + ".get.parameters[?(@.name == 'size')].schema.maximum").value(100))
                .andExpect(jsonPath("$.paths['/api/customers/me/notifications/unread-count'].get.summary").value("Count unread Notifications"))
                .andExpect(jsonPath("$.paths['/api/customers/me/notifications/{notificationReference}/read'].post.responses['404']").exists())
                .andExpect(jsonPath("$.paths['/api/customers/me/notifications/read-all'].post.responses['200']").exists())
                .andExpect(jsonPath("$.components.schemas.NotificationResponse.properties.readAt.description").value(containsString("left out")))
                .andExpect(jsonPath("$.components.schemas.NotificationKind.description").value(containsString("CARD_AUTHORIZATION_REVERSED")));
    }

    @Test
    void swaggerUiIsPublic() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    @Test
    void auditEventDetailsAreAnObject() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.AuditEventResponse.properties.details.type").value("object"));
    }
}
