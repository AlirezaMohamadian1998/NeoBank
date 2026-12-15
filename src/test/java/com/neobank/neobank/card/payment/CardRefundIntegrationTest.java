package com.neobank.neobank.card.payment;

import com.neobank.neobank.internalaccount.InternalAccountFixtures;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.payment.dto.CardRefundResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.ProviderRateCache;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CardRefundIntegrationTest extends CardIntegrationTestSupport {

    private static final String CARD_REFERENCE = "2".repeat(32);
    private static final String MERCHANT_EMAIL = "merchant@example.com";
    private static final String MERCHANT_ACCOUNT_NUMBER = "98".repeat(7);
    private static final String MERCHANT_USD_ACCOUNT_NUMBER = "97".repeat(7);

    @MockitoBean
    private ProviderRateCache providerRateCache;

    @BeforeEach
    void setUpCardRefundFixture() {
        account.getLedgerAccount().credit(new BigDecimal("1000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        internalAccountRepository.save(createSettlementAccount("9".repeat(32), CurrencyCode.TRY));

        savedActiveDebitCard(CARD_REFERENCE, TestCardLimits.generous());

        Customer merchantCustomer = customerRepository.save(
                Customer.createNew(MERCHANT_EMAIL, "{bcrypt}password-hash", "Merchant Owner")
        );

        accountRepository.save(createAccount(MERCHANT_ACCOUNT_NUMBER, "5".repeat(32), CurrencyCode.TRY, merchantCustomer));
        accountRepository.save(createAccount(MERCHANT_USD_ACCOUNT_NUMBER, "6".repeat(32), CurrencyCode.USD, merchantCustomer));
    }

    @Test
    void merchantOwnerRefundsPurchaseAsNewTransactionAndMoneyReturnsToCard() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);

        CardRefundResponse response = readRefund(
                refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.purchaseReference").value(purchaseReference))
                        .andExpect(jsonPath("$.requestedAmount").value(250.00))
                        .andExpect(jsonPath("$.debitedAmount").value(250.00))
                        .andExpect(jsonPath("$.debitedCurrency").value("TRY"))
                        .andExpect(jsonPath("$.balanceAfter").value(0.00))
                        .andExpect(jsonPath("$.merchantName").value("Test merchant"))
                        .andExpect(jsonPath("$.merchantAccountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                        .andExpect(jsonPath("$.cardLastFourDigits").value("1234"))
                        .andExpect(jsonPath("$.createdAt").isNotEmpty())
        );

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("1000.00");

        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER))
                .isEqualByComparingTo("0.00");

        BankTransaction purchaseTransaction = bankTransactionRepository.findByReference(purchaseReference).orElseThrow();
        BankTransaction refundTransaction = bankTransactionRepository.findByReference(response.refundReference()).orElseThrow();

        assertThat(purchaseTransaction.getStatus())
                .isSameAs(TransactionStatus.REFUNDED);

        assertThat(purchaseTransaction.getEntries())
                .hasSize(2);

        assertThat(refundTransaction.getTransactionType())
                .isSameAs(TransactionType.CARD_REFUND);

        assertThat(refundTransaction.getStatus())
                .isSameAs(TransactionStatus.COMPLETED);

        assertThat(refundTransaction.getEntries())
                .hasSize(2);

        assertThat(refundTransaction.getFxInfo())
                .isNull();

        assertThat(idempotencyRecordRepository.findByIdempotencyKeyAndCustomer_Email("a".repeat(32), MERCHANT_EMAIL))
                .hasValueSatisfying(idempotencyRecord -> assertThat(idempotencyRecord.getResultReference())
                        .isEqualTo(response.refundReference()));

        assertThat(bankTransactionRepository.count())
                .isEqualTo(2);

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(4);

        assertThat(cardRefundDetailsRepository.count())
                .isOne();
    }

    @Test
    void refundStillReachesAFrozenAccount() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);
        freezeAndSave(account.getLedgerAccount());

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER)).isEqualByComparingTo("0.00");
    }

    @Test
    void refundForAClosedAccountGoesToItsPayoutAccount() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "1000.00", CurrencyCode.TRY);
        Account payoutAccount = accountRepository.save(createAccount("11111111111111", "a".repeat(32), CurrencyCode.TRY, customer));
        closeAndSave(account, payoutAccount);

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        assertThat(balanceOf(payoutAccount.getAccountNumber())).isEqualByComparingTo("1000.00");
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("0.00");
    }

    @Test
    void refundFollowsPayoutAccountsThatClosedLaterToTheOpenOne() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "1000.00", CurrencyCode.TRY);
        Account firstPayoutAccount = accountRepository.save(createAccount("11111111111111", "a".repeat(32), CurrencyCode.TRY, customer));
        Account lastPayoutAccount = accountRepository.save(createAccount("22222222222222", "b".repeat(32), CurrencyCode.USD, customer));
        closeAndSave(account, firstPayoutAccount);
        closeAndSave(firstPayoutAccount, lastPayoutAccount);

        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        assertThat(balanceOf(lastPayoutAccount.getAccountNumber())).isEqualByComparingTo("25.00");
        assertThat(balanceOf(firstPayoutAccount.getAccountNumber())).isEqualByComparingTo("0.00");
    }

    @Test
    void replayWithSameIdempotencyKeyReturnsSameRefundWithoutMovingMoneyAgain() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);

        CardRefundResponse first = readRefund(
                refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                        .andExpect(status().isCreated())
        );

        CardRefundResponse replay = readRefund(
                refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                        .andExpect(status().isCreated())
        );

        assertThat(replay.refundReference())
                .isEqualTo(first.refundReference());

        assertThat(replay.balanceAfter())
                .isEqualByComparingTo(first.balanceAfter());

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("1000.00");

        assertThat(cardRefundDetailsRepository.count())
                .isOne();

        assertThat(bankTransactionRepository.count())
                .isEqualTo(2);
    }

    @Test
    void secondRefundWithNewIdempotencyKeyIsRejected() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "b".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Card purchase not refundable"))
                .andExpect(jsonPath("$.detail").value("Card purchase is already refunded"));

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("1000.00");

        assertThat(cardRefundDetailsRepository.count())
                .isOne();
    }

    @Test
    void refundKeyReusedForAnotherPurchaseIsAConflictAndMovesNoMoney() throws Exception {
        String firstPurchase = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);
        String secondPurchase = transactionReferenceOf(
                purchase(CARD_REFERENCE, MERCHANT_ACCOUNT_NUMBER, "100.00", CurrencyCode.TRY, "d".repeat(32)));

        refund(MERCHANT_ACCOUNT_NUMBER, firstPurchase, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated());

        refund(MERCHANT_ACCOUNT_NUMBER, secondPurchase, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("900.00");
        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER)).isEqualByComparingTo("100.00");
        assertThat(statusOf(secondPurchase)).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(cardRefundDetailsRepository.count()).isOne();
    }

    @Test
    void frozenMerchantAccountCannotRefund() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);
        freezeAndSave(accountRepository.findByAccountNumber(MERCHANT_ACCOUNT_NUMBER).orElseThrow().getLedgerAccount());

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("750.00");
        assertThat(balanceOf(MERCHANT_ACCOUNT_NUMBER)).isEqualByComparingTo("250.00");
        assertThat(statusOf(purchaseReference)).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(cardRefundDetailsRepository.count()).isZero();
    }

    @Test
    void closedMerchantAccountCannotRefund() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);
        Account merchantAccount = accountRepository.findByAccountNumber(MERCHANT_ACCOUNT_NUMBER).orElseThrow();
        // An account only closes empty
        merchantAccount.getLedgerAccount().debit(new BigDecimal("250.00"));
        ledgerAccountRepository.save(merchantAccount.getLedgerAccount());
        closeAndSave(merchantAccount, accountRepository.findByAccountNumber(MERCHANT_USD_ACCOUNT_NUMBER).orElseThrow());

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));

        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("750.00");
        assertThat(statusOf(purchaseReference)).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(cardRefundDetailsRepository.count()).isZero();
    }

    @Test
    void cardholderCannotRefundOwnPurchase() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), customer.getEmail())
                .andExpect(status().isNotFound());

        refund(account.getAccountNumber(), purchaseReference, "b".repeat(32), customer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card purchase not found"));

        assertThat(bankTransactionRepository.findByReference(purchaseReference).orElseThrow().getStatus())
                .isSameAs(TransactionStatus.COMPLETED);

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("750.00");
    }

    @Test
    void purchaseAtOutsideMerchantCannotBeRefundedThroughThisEndpoint() throws Exception {
        String purchaseReference = purchase(null, "250.00", CurrencyCode.TRY);

        refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card purchase not found"));

        assertThat(bankTransactionRepository.findByReference(purchaseReference).orElseThrow().getStatus())
                .isSameAs(TransactionStatus.COMPLETED);
    }

    @Test
    void unknownPurchaseReferenceReturnsNotFound() throws Exception {
        refund(MERCHANT_ACCOUNT_NUMBER, "f".repeat(32), "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Card purchase not found"));
    }

    @Test
    void historyLetsMerchantFindPurchaseReferenceAndLinksRefundToPurchaseForCardholder() throws Exception {
        String purchaseReference = purchase(MERCHANT_ACCOUNT_NUMBER, "250.00", CurrencyCode.TRY);

        // The merchant finds the reference to refund in their own history.
        mockMvc.perform(get("/api/transactions")
                        .param("type", "CARD_PURCHASE")
                        .with(user(MERCHANT_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].accountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].transactionReference").value(purchaseReference));

        CardRefundResponse refund = readRefund(
                refund(MERCHANT_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                        .andExpect(status().isCreated())
        );

        // Cardholder: the purchase row and the refund row share the purchase reference.
        mockMvc.perform(get("/api/transactions")
                        .param("type", "CARD_PURCHASE")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].transactionReference").value(purchaseReference))
                .andExpect(jsonPath("$.content[0].refunded").value(true));

        mockMvc.perform(get("/api/transactions")
                        .param("type", "CARD_REFUND")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.content[0].transactionReference").value(refund.refundReference()))
                .andExpect(jsonPath("$.content[0].transactionType").value("CARD_REFUND"))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].appliedAmount").value(250.00))
                .andExpect(jsonPath("$.content[0].balanceAfter").value(1000.00))
                .andExpect(jsonPath("$.content[0].merchantName").value("Test merchant"))
                .andExpect(jsonPath("$.content[0].cardReference").doesNotExist())
                .andExpect(jsonPath("$.content[0].cardLastFourDigits").doesNotExist())
                .andExpect(jsonPath("$.content[0].purchaseReference").value(purchaseReference));

        // Merchant: the sale is marked refunded and the refund row links back to it.
        mockMvc.perform(get("/api/transactions")
                        .param("type", "CARD_PURCHASE")
                        .with(user(MERCHANT_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].refunded").value(true));

        mockMvc.perform(get("/api/transactions")
                        .param("type", "CARD_REFUND")
                        .with(user(MERCHANT_EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].accountNumber").value(MERCHANT_ACCOUNT_NUMBER))
                .andExpect(jsonPath("$.content[0].transactionReference").value(refund.refundReference()))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].appliedAmount").value(250.00))
                .andExpect(jsonPath("$.content[0].cardReference").doesNotExist())
                .andExpect(jsonPath("$.content[0].merchantName").doesNotExist())
                .andExpect(jsonPath("$.content[0].purchaseReference").value(purchaseReference));
    }

    @Test
    void crossCurrencyRefundCreditsCardAtCurrentRate() throws Exception {
        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("40.00"));

        // 10 USD at 40 TRY per USD debits 400 TRY from the card's account.
        String purchaseReference = purchase(MERCHANT_USD_ACCOUNT_NUMBER, "10.00", CurrencyCode.USD);

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("600.00");

        given(providerRateCache.getLatestRates()).willReturn(usdBasedRates("42.50"));

        refund(MERCHANT_USD_ACCOUNT_NUMBER, purchaseReference, "a".repeat(32), MERCHANT_EMAIL)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requestedAmount").value(10.00))
                .andExpect(jsonPath("$.requestedCurrency").value("USD"))
                .andExpect(jsonPath("$.debitedAmount").value(10.00))
                .andExpect(jsonPath("$.debitedCurrency").value("USD"));

        assertThat(balanceOf(account.getAccountNumber()))
                .as("credited 425.00 TRY at the refund-time rate")
                .isEqualByComparingTo("1025.00");

        assertThat(balanceOf(MERCHANT_USD_ACCOUNT_NUMBER))
                .isEqualByComparingTo("0.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.USD).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo("0.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.TRY).orElseThrow().getLedgerAccount()))
                .as("the refund paid out 25.00 TRY more than the purchase took in")
                .isEqualByComparingTo("-25.00");
    }

    private String purchase(String merchantAccountNumber, String amount, CurrencyCode currency) throws Exception {
        return transactionReferenceOf(purchase(CARD_REFERENCE, merchantAccountNumber, amount, currency, "c".repeat(32)));
    }

    private TransactionStatus statusOf(String transactionReference) {
        return bankTransactionRepository.findByReference(transactionReference).orElseThrow().getStatus();
    }

    private CardRefundResponse readRefund(ResultActions resultActions) throws Exception {
        return objectMapper.readValue(resultActions.andReturn().getResponse().getContentAsString(), CardRefundResponse.class);
    }

    private Account createAccount(String accountNumber, String ledgerReference, CurrencyCode currency, Customer owner) {
        return Account.createNew(
                accountNumber,
                ledgerReference,
                "merchant",
                AccountType.CURRENT,
                owner,
                currency
        );
    }
}
