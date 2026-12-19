package com.neobank.neobank.card.payment;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.credit.dto.CreditCardRetrieveResponse;
import com.neobank.neobank.card.payment.dto.CardCaptureResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.shared.MutableClock;
import com.neobank.neobank.shared.MutableClockConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(MutableClockConfiguration.class)
class CardAuthorizationListIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);

    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);

    private static final String MERCHANT_EMAIL = "merchant@example.com";

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CardAuthorizationService cardAuthorizationService;

    private String captured;

    private String capturedPurchase;

    private String released;

    private String authorized;

    @BeforeEach
    void authorizeThree() throws Exception {
        mutableClock.setInstant(Instant.parse("2026-03-01T10:00:00Z"));

        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());
        savedMerchantAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER, "3".repeat(32), CurrencyCode.TRY);

        captured = authorize(MERCHANT_ACCOUNT_NUMBER, "300.00", "1".repeat(32));
        String captureBody = capture(MERCHANT_ACCOUNT_NUMBER, captured, "250.00", "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        capturedPurchase = objectMapper.readValue(captureBody, CardCaptureResponse.class).purchaseReference();

        mutableClock.advance(Duration.ofHours(1));
        released = authorize(MERCHANT_ACCOUNT_NUMBER, "200.00", "2".repeat(32));
        cardAuthorizationService.releaseForMerchant(MERCHANT_ACCOUNT_NUMBER, released, MERCHANT_EMAIL);

        mutableClock.advance(Duration.ofHours(1));
        authorized = authorize(MERCHANT_ACCOUNT_NUMBER, "100.00", "3".repeat(32));
    }

    @AfterEach
    void resetClock() {
        mutableClock.reset();
    }

    @Test
    void cardholderSeesOutgoingAuthorizationsNewestFirstWithTheHeldAmount() throws Exception {
        list(customer.getEmail(), null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(authorized))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.content[0].heldAmount").value(100.00))
                .andExpect(jsonPath("$.content[0].heldCurrency").value("TRY"))
                .andExpect(jsonPath("$.content[0].cardReference").value(CARD_REFERENCE))
                .andExpect(jsonPath("$.content[0].authorizedAt").value("2026-03-01T12:00:00Z"))
                .andExpect(jsonPath("$.content[0].expiresAt").value("2026-03-08T12:00:00Z"))
                .andExpect(jsonPath("$.content[1].authorizationReference").value(released))
                .andExpect(jsonPath("$.content[1].status").value("RELEASED"))
                .andExpect(jsonPath("$.content[2].authorizationReference").value(captured))
                .andExpect(jsonPath("$.content[2].capturedAmount").value(250.00))
                .andExpect(jsonPath("$.content[2].purchaseReference").isNotEmpty());
    }

    @Test
    void merchantSeesIncomingAuthorizationsWithoutTheCustomersDetails() throws Exception {
        list(MERCHANT_EMAIL, null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(authorized))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].merchantAccountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.content[0].amount").value(100.00))
                .andExpect(jsonPath("$.content[0].capturedAmount").isEmpty())
                .andExpect(jsonPath("$.content[2].authorizationReference").value(captured))
                .andExpect(jsonPath("$.content[2].capturedAmount").value(250.00))
                .andExpect(jsonPath("$.content[2].purchaseReference").isNotEmpty())
                .andExpect(jsonPath("$.content[2].cardLastFourDigits").isNotEmpty())
                .andExpect(jsonPath("$.content[2].heldAmount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.content[2].cardReference").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.content[2].linkedAccountNumber").doesNotHaveJsonPath());
    }

    @Test
    void directionFilterKeepsOnlyOneSide() throws Exception {
        list(customer.getEmail(), "CREDIT", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));

        list(MERCHANT_EMAIL, "DEBIT", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));

        list(MERCHANT_EMAIL, "CREDIT", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3));
    }

    @Test
    void statusFilterKeepsOnlyThatStatus() throws Exception {
        list(MERCHANT_EMAIL, null, "AUTHORIZED", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(authorized));

        list(customer.getEmail(), null, "CAPTURED", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(captured));
    }

    @Test
    void aPurchaseIsMarkedRefundedOnBothSidesOnlyAfterItsRefund() throws Exception {
        list(MERCHANT_EMAIL, null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[2].authorizationReference").value(captured))
                .andExpect(jsonPath("$.content[2].purchaseRefunded").value(false));

        refund(MERCHANT_ACCOUNT_NUMBER, capturedPurchase, "b".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        list(MERCHANT_EMAIL, null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].purchaseRefunded").value(false))
                .andExpect(jsonPath("$.content[1].purchaseRefunded").value(false))
                .andExpect(jsonPath("$.content[2].authorizationReference").value(captured))
                .andExpect(jsonPath("$.content[2].status").value("CAPTURED"))
                .andExpect(jsonPath("$.content[2].purchaseRefunded").value(true));

        list(customer.getEmail(), null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[2].authorizationReference").value(captured))
                .andExpect(jsonPath("$.content[2].purchaseRefunded").value(true));
    }

    @Test
    void purchaseRefundedFilterSplitsRefundedPurchasesFromTheRest() throws Exception {
        refund(MERCHANT_ACCOUNT_NUMBER, capturedPurchase, "b".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());
        capture(MERCHANT_ACCOUNT_NUMBER, authorized, "100.00", "c".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        list(MERCHANT_EMAIL, null, null, "true")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(captured));

        list(MERCHANT_EMAIL, null, null, "false")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(authorized))
                .andExpect(jsonPath("$.content[1].authorizationReference").value(released));

        list(MERCHANT_EMAIL, null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3));

        list(MERCHANT_EMAIL, "CREDIT", "CAPTURED", "false")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(authorized));

        list(customer.getEmail(), "DEBIT", null, "true")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(captured));
    }

    @Test
    void paymentIntoOwnAccountIsOutgoingUnfilteredAndIncomingWhenFilteredByCredit() throws Exception {
        accountRepository.save(Account.createNew(
                "55".repeat(7), "5".repeat(32), "shop", AccountType.CURRENT, customer, CurrencyCode.TRY));

        String own = authorize("55".repeat(7), "50.00", "4".repeat(32));

        list(customer.getEmail(), null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(own))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"));

        list(customer.getEmail(), "CREDIT", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(own))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].merchantAccountNumber").value("55".repeat(7)))
                .andExpect(jsonPath("$.content[0].amount").value(50.00))
                .andExpect(jsonPath("$.content[0].heldAmount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.content[0].cardReference").doesNotHaveJsonPath());

        list(customer.getEmail(), "DEBIT", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(own))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].heldAmount").value(50.00));

        listForAccount(customer.getEmail(), "55".repeat(7))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(own))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].merchantAccountNumber").value("55".repeat(7)));

        listForAccount(customer.getEmail(), account.getAccountNumber())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(own))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"));
    }

    @Test
    void accountFilterKeepsOnlyThatAccountsAuthorizations() throws Exception {
        savedMerchantAccount("other@example.com", "76".repeat(7), "4".repeat(32), CurrencyCode.TRY);
        authorize("76".repeat(7), "10.00", "5".repeat(32));

        listForAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].merchantAccountNumber").value(MERCHANT_ACCOUNT_NUMBER));

        listForAccount(customer.getEmail(), account.getAccountNumber())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4));
    }

    @Test
    void creditCardAuthorizationsAreOutgoingOnTheCreditAccount() throws Exception {
        CreditCardRetrieveResponse creditCard = issueAndActivateCreditCard(CurrencyCode.TRY, "6".repeat(32));

        String onCredit = authorizationOf(
                purchase(creditCard.cardReference(), MERCHANT_ACCOUNT_NUMBER, "40.00", CurrencyCode.TRY, "7".repeat(32))
        ).authorizationReference();

        listForAccount(customer.getEmail(), creditCard.creditAccountNumber())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].authorizationReference").value(onCredit))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].linkedAccountNumber").value(creditCard.creditAccountNumber()));

        list(customer.getEmail(), "DEBIT", null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(4));
    }

    @Test
    void anotherCustomersOrUnknownAccountIsNotFound() throws Exception {
        listForAccount(customer.getEmail(), MERCHANT_ACCOUNT_NUMBER)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Account not found"));

        listForAccount(customer.getEmail(), "12".repeat(7))
                .andExpect(status().isNotFound());

        listForAccount(customer.getEmail(), "123")
                .andExpect(status().isBadRequest());
    }

    @Test
    void customerWithoutCardsOrPaymentsSeesAnEmptyList() throws Exception {
        customerRepository.save(Customer.createNew("nobody@example.com", "{bcrypt}x", "No Body"));

        list("nobody@example.com", null, null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void requestedSortIsIgnoredAndTheListStaysNewestFirst() throws Exception {
        mockMvc.perform(get("/api/card-authorizations")
                        .param("sort", "amount,desc")
                        .with(user(MERCHANT_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].authorizationReference").value(authorized));
    }

    @Test
    void unknownFilterValuesAreRejected() throws Exception {
        list(customer.getEmail(), null, "PENDING", null)
                .andExpect(status().isBadRequest());

        list(customer.getEmail(), "IN", null, null)
                .andExpect(status().isBadRequest());
    }

    @Test
    void cardholderSeesSingleAuthorizationByReference() throws Exception {
        mockMvc.perform(get("/api/card-authorizations/{reference}", captured)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorizationReference").value(captured))
                .andExpect(jsonPath("$.direction").value("DEBIT"))
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.heldAmount").value(300.00))
                .andExpect(jsonPath("$.capturedAmount").value(250.00))
                .andExpect(jsonPath("$.purchaseReference").value(capturedPurchase))
                .andExpect(jsonPath("$.cardReference").value(CARD_REFERENCE));

        CreditCardRetrieveResponse creditCard = issueAndActivateCreditCard(CurrencyCode.TRY, "c".repeat(32));
        String creditAuth = authorizationOf(
                purchase(creditCard.cardReference(), MERCHANT_ACCOUNT_NUMBER, "150.00", CurrencyCode.TRY, "d".repeat(32))
        ).authorizationReference();

        mockMvc.perform(get("/api/card-authorizations/{reference}", creditAuth)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorizationReference").value(creditAuth))
                .andExpect(jsonPath("$.direction").value("DEBIT"))
                .andExpect(jsonPath("$.linkedAccountNumber").value(creditCard.creditAccountNumber()));
    }

    @Test
    void merchantSeesSingleAuthorizationWithoutCardholderDetails() throws Exception {
        mockMvc.perform(get("/api/card-authorizations/{reference}", authorized)
                        .with(user(MERCHANT_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorizationReference").value(authorized))
                .andExpect(jsonPath("$.direction").value("CREDIT"))
                .andExpect(jsonPath("$.status").value("AUTHORIZED"))
                .andExpect(jsonPath("$.merchantAccountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.amount").value(100.00))
                .andExpect(jsonPath("$.heldAmount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.cardReference").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.linkedAccountNumber").doesNotHaveJsonPath());
    }

    @Test
    void aPaymentWithAnOwnCardIntoAnOwnAccountIsShownFromTheCardholderSide() throws Exception {
        accountRepository.save(Account.createNew(
                "55".repeat(7), "5".repeat(32), "shop", AccountType.CURRENT, customer, CurrencyCode.TRY));

        String own = authorize("55".repeat(7), "50.00", "e".repeat(32));

        mockMvc.perform(get("/api/card-authorizations/{reference}", own)
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorizationReference").value(own))
                .andExpect(jsonPath("$.direction").value("DEBIT"))
                .andExpect(jsonPath("$.cardReference").value(CARD_REFERENCE));
    }

    @Test
    void anotherCustomerOrUnknownAuthorizationReferenceIsNotFound() throws Exception {
        customerRepository.save(Customer.createNew("stranger@example.com", "{bcrypt}x", "Stranger"));

        mockMvc.perform(get("/api/card-authorizations/{reference}", authorized)
                        .with(user("stranger@example.com")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card authorization not found"));

        mockMvc.perform(get("/api/card-authorizations/{reference}", "f".repeat(32))
                        .with(user(customer.getEmail())))
                .andExpect(status().isNotFound());
    }

    @Test
    void aMalformedAuthorizationReferenceIsRejected() throws Exception {
        mockMvc.perform(get("/api/card-authorizations/{reference}", "not-hex")
                        .with(user(customer.getEmail())))
                .andExpect(status().isBadRequest());
    }

    private String authorize(String merchantAccountNumber, String amount, String idempotencyKey) throws Exception {
        return authorizationOf(purchase(CARD_REFERENCE, merchantAccountNumber, amount, CurrencyCode.TRY, idempotencyKey))
                .authorizationReference();
    }

    private ResultActions listForAccount(String email, String accountNumber) throws Exception {
        return mockMvc.perform(get("/api/card-authorizations")
                .param("accountNumber", accountNumber)
                .with(user(email)));
    }

    private ResultActions list(String email, String direction, String status, String purchaseRefunded) throws Exception {
        var request = get("/api/card-authorizations").with(user(email));

        if(direction != null) {
            request.param("direction", direction);
        }

        if(status != null) {
            request.param("status", status);
        }

        if(purchaseRefunded != null) {
            request.param("purchaseRefunded", purchaseRefunded);
        }

        return mockMvc.perform(request);
    }
}
