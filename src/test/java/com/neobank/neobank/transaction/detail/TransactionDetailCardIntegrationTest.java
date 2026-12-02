package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.payment.dto.CardRefundResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.shared.money.CurrencyCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransactionDetailCardIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);
    private static final String MERCHANT_EMAIL = "merchant@example.com";
    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);

    @BeforeEach
    void setUpCardDetailFixture() {
        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());
        savedMerchantAccount(MERCHANT_EMAIL, MERCHANT_ACCOUNT_NUMBER, "5".repeat(32), CurrencyCode.TRY);
    }

    @Test
    void purchaseShowsCardDataToTheCardholderAndHidesItFromTheMerchant() throws Exception {
        String purchaseReference = purchaseAt(MERCHANT_ACCOUNT_NUMBER, "a".repeat(32));

        getTransaction(purchaseReference, customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("CARD_PURCHASE"))
                .andExpect(jsonPath("$.merchantName").value("Test merchant"))
                .andExpect(jsonPath("$.cardReference").value(CARD_REFERENCE))
                .andExpect(jsonPath("$.cardLastFourDigits").value("1234"))
                .andExpect(jsonPath("$.refundReference").doesNotExist())
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"));

        getTransaction(purchaseReference, MERCHANT_EMAIL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("CARD_PURCHASE"))
                .andExpect(jsonPath("$.merchantName").doesNotExist())
                .andExpect(jsonPath("$.cardReference").doesNotExist())
                .andExpect(jsonPath("$.cardLastFourDigits").doesNotExist())
                .andExpect(jsonPath("$.refundReference").doesNotExist())
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.entries[0].direction").value("CREDIT"));
    }

    @Test
    void refundedPurchaseShowsTheRefundReferenceToBothSides() throws Exception {
        String purchaseReference = purchaseAt(MERCHANT_ACCOUNT_NUMBER, "a".repeat(32));
        String refundReference = refundOf(purchaseReference);

        getTransaction(purchaseReference, customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"))
                .andExpect(jsonPath("$.refundReference").value(refundReference));

        getTransaction(purchaseReference, MERCHANT_EMAIL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundReference").value(refundReference));
    }

    @Test
    void refundShowsCardDataToTheCardholderAndOnlyThePurchaseToTheMerchant() throws Exception {
        String purchaseReference = purchaseAt(MERCHANT_ACCOUNT_NUMBER, "a".repeat(32));
        String refundReference = refundOf(purchaseReference);

        getTransaction(refundReference, customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("CARD_REFUND"))
                .andExpect(jsonPath("$.merchantName").value("Test merchant"))
                .andExpect(jsonPath("$.cardReference").value(CARD_REFERENCE))
                .andExpect(jsonPath("$.cardLastFourDigits").value("1234"))
                .andExpect(jsonPath("$.purchaseReference").value(purchaseReference))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("CREDIT"));

        getTransaction(refundReference, MERCHANT_EMAIL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("CARD_REFUND"))
                .andExpect(jsonPath("$.merchantName").doesNotExist())
                .andExpect(jsonPath("$.cardReference").doesNotExist())
                .andExpect(jsonPath("$.cardLastFourDigits").doesNotExist())
                .andExpect(jsonPath("$.purchaseReference").value(purchaseReference))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"));
    }

    @Test
    void purchaseAtTheCardholdersOwnMerchantAccountShowsTheCardholderViewWithBothEntries() throws Exception {
        Account ownMerchantAccount = accountRepository.save(Account.createNew(
                "76".repeat(7),
                "7".repeat(32),
                "shop",
                AccountType.CURRENT,
                customer,
                CurrencyCode.TRY
        ));

        String purchaseReference = purchaseAt(ownMerchantAccount.getAccountNumber(), "a".repeat(32));

        getTransaction(purchaseReference, customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cardReference").value(CARD_REFERENCE))
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.entries[1].accountNumber").value(ownMerchantAccount.getAccountNumber()));
    }

    private String purchaseAt(String merchantAccountNumber, String idempotencyKey) throws Exception {
        return transactionReferenceOf(purchase(CARD_REFERENCE, merchantAccountNumber, "100.00", CurrencyCode.TRY, idempotencyKey));
    }

    private String refundOf(String purchaseReference) throws Exception {
        String body = refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "b".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return objectMapper.readValue(body, CardRefundResponse.class).refundReference();
    }

    private ResultActions getTransaction(String transactionReference, String email) throws Exception {
        return mockMvc.perform(get("/api/transactions/{transactionReference}", transactionReference)
                .with(jwt().jwt(jwt -> jwt.subject(email))));
    }
}
