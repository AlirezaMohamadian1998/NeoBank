package com.neobank.neobank.card.payment;

import com.neobank.neobank.internalaccount.InternalAccountFixtures;
import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.card.CardStatus;
import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.payment.dto.CardPurchaseRequest;
import com.neobank.neobank.card.payment.dto.CardAuthorizationResponse;
import com.neobank.neobank.card.support.CardIntegrationTestSupport;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxProviderUnavailableException;
import com.neobank.neobank.fx.ProviderRateCache;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.YearMonth;

import static com.neobank.neobank.support.TestFixtures.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CardPaymentIntegrationTest extends CardIntegrationTestSupport {

    @MockitoBean
    private ProviderRateCache providerRateCache;

    private DebitCard debitCard;

    @BeforeEach
    void setUpCardPaymentFixture() {
        account.getLedgerAccount().credit(new BigDecimal("10000.00"));
        ledgerAccountRepository.save(account.getLedgerAccount());

        internalAccountRepository.save(createSettlementAccount("9".repeat(32), CurrencyCode.TRY));
        internalAccountRepository.save(createSettlementAccount("8".repeat(32), CurrencyCode.USD));

        debitCard = savedActiveDebitCard("2".repeat(32), TestCardLimits.generous());
    }

    @Test
    void customerCanPayExternalMerchantWithOwnedActiveCard() throws Exception {
        CardPurchaseRequest request = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                "Coffee",
                "Test merchant"
        );

        MvcResult mvcResult = purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.authorizationReference").isNotEmpty())
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.amount").value(250.00))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.heldAmount").value(250.00))
                .andExpect(jsonPath("$.heldCurrency").value("TRY"))
                .andExpect(jsonPath("$.merchantName").value("Test merchant"))
                .andExpect(jsonPath("$.cardLastFourDigits").value(debitCard.getLastFourDigits()))
                .andExpect(jsonPath("$.cardReference").value("2".repeat(32)))
                .andExpect(jsonPath("$.linkedAccountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.authorizedAt").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.purchaseReference").isNotEmpty())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.card").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.merchantLedgerAccount").doesNotHaveJsonPath())
                .andReturn();

        CardAuthorizationResponse response = objectMapper.readValue(mvcResult.getResponse().getContentAsString(), CardAuthorizationResponse.class);

        assertThat(Duration.between(response.authorizedAt(), response.expiresAt()))
                .isCloseTo(Duration.ofDays(7), Duration.ofSeconds(1));

        Account savedAccount = accountRepository.findByAccountNumberAndCustomer_Email(account.getAccountNumber(), customer.getEmail())
                .orElseThrow();

        InternalAccount settlementAccount = internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, CurrencyCode.TRY)
                .orElseThrow();

        assertThat(savedAccount.getBalance())
                .isEqualByComparingTo("9750.00");

        assertThat(savedAccount.getLedgerAccount().getHeldAmount())
                .isEqualByComparingTo("0.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, settlementAccount.getLedgerAccount()))
                .isEqualByComparingTo("9750.00");

        assertThat(bankTransactionRepository.count())
                .isOne();

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(2);

        assertThat(cardPurchaseDetailsRepository.count())
                .isOne();

        BankTransaction savedTransaction = bankTransactionRepository.findAll().getFirst();

        assertThat(response.purchaseReference())
                .isEqualTo(savedTransaction.getReference());

        assertThat(savedTransaction.getTransactionType())
                .isSameAs(TransactionType.CARD_PURCHASE);

        assertThat(savedTransaction.getStatus())
                .isSameAs(TransactionStatus.COMPLETED);

        assertThat(savedTransaction.getRequestedAmount())
                .isEqualByComparingTo(request.amount());

        assertThat(savedTransaction.getNote())
                .isEqualTo(request.note());

        transactionTemplate.executeWithoutResult(status -> {
            CardPurchaseDetails savedDetails = cardPurchaseDetailsRepository.findByBankTransaction_Reference(savedTransaction.getReference())
                    .orElseThrow();

            assertThat(savedDetails.getMerchantName())
                    .isEqualTo(request.merchantName());

            assertThat(savedDetails.getCardReference())
                    .isEqualTo("2".repeat(32));

            assertThat(savedDetails.getCardLastFourDigits())
                    .isEqualTo(debitCard.getLastFourDigits());

            assertThat(savedDetails.getBankTransaction().getEntries())
                    .extracting(LedgerEntry::getDirection, entry -> entry.getLedgerAccount().getId())
                    .containsExactlyInAnyOrder(
                            tuple(EntryDirection.DEBIT, savedAccount.getLedgerAccount().getId()),
                            tuple(EntryDirection.CREDIT, settlementAccount.getLedgerAccount().getId())
                    );

            assertThat(bankTransactionRepository.findById(savedTransaction.getId()).orElseThrow().getFxInfo())
                    .isNull();

            CardAuthorization authorization = cardAuthorizationRepository.findByReference(response.authorizationReference())
                    .orElseThrow();

            assertThat(authorization.getStatus())
                    .isSameAs(CardAuthorizationStatus.CAPTURED);

            assertThat(authorization.getPurchaseTransaction().getId())
                    .isEqualTo(savedTransaction.getId());
        });

        IdempotencyRecord idempotencyRecord = idempotencyRecordRepository.findAll().getFirst();

        assertThat(idempotencyRecord.getIdempotencyKey())
                .isEqualTo("1".repeat(32));

        assertThat(idempotencyRecord.getResultReference())
                .isEqualTo(response.authorizationReference());
    }

    @Test
    void paymentToMerchantAccountOnlyHoldsTheMoneyUntilTheMerchantCaptures() throws Exception {
        Account merchantAccount = savedMerchantAccount("merchant@example.com", "98".repeat(7), "3".repeat(32), CurrencyCode.TRY);

        CardAuthorizationResponse response = authorizationOf(
                purchase("2".repeat(32), "98".repeat(7), "800.00", CurrencyCode.TRY, "1".repeat(32)));

        assertThat(response.status())
                .isSameAs(CardAuthorizationStatus.AUTHORIZED);

        assertThat(response.heldAmount())
                .isEqualByComparingTo("800.00");

        assertThat(response.purchaseReference())
                .isNull();

        Account savedAccount = accountRepository.findByAccountNumber(account.getAccountNumber()).orElseThrow();

        assertThat(savedAccount.getBalance())
                .isEqualByComparingTo("10000.00");

        assertThat(savedAccount.getLedgerAccount().getHeldAmount())
                .isEqualByComparingTo("800.00");

        assertThat(balanceOf(merchantAccount.getAccountNumber()))
                .isEqualByComparingTo("0.00");

        mockMvc.perform(get("/api/accounts/{accountNumber}", account.getAccountNumber())
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(10000.00))
                .andExpect(jsonPath("$.availableBalance").value(9200.00));

        assertThat(bankTransactionRepository.count())
                .isZero();

        assertThat(cardPurchaseDetailsRepository.count())
                .isZero();
    }

    @Test
    void customerCanPayMerchantAccountInAnotherCurrencyAndFxSnapshotIsPersisted() throws Exception {
        Account merchantAccount = savedMerchantAccount("merchant@example.com", "98".repeat(7), "3".repeat(32), CurrencyCode.USD);

        given(providerRateCache.getLatestRates())
                .willReturn(usdBasedRates("40.00"));

        CardAuthorizationResponse response = authorizationOf(
                purchase("2".repeat(32), "98".repeat(7), "100.00", CurrencyCode.USD, "1".repeat(32)));

        assertThat(response.amount())
                .isEqualByComparingTo("100.00");

        assertThat(response.currency())
                .isSameAs(CurrencyCode.USD);

        assertThat(response.heldAmount())
                .isEqualByComparingTo("4000.00");

        assertThat(response.heldCurrency())
                .isSameAs(CurrencyCode.TRY);

        // the rate moves after authorization, but the capture still uses the one fixed at authorization
        given(providerRateCache.getLatestRates())
                .willReturn(usdBasedRates("45.00"));

        capture("98".repeat(7), response.authorizationReference(), "100.00", "2".repeat(32), "merchant@example.com")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.creditedAmount").value(100.00))
                .andExpect(jsonPath("$.creditedCurrency").value("USD"));

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("6000.00");

        assertThat(balanceOf(merchantAccount.getAccountNumber()))
                .isEqualByComparingTo("100.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, CurrencyCode.TRY).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo("10000.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, CurrencyCode.USD).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo("10000.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.TRY).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo("4000.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.USD).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo("-100.00");

        transactionTemplate.executeWithoutResult(status -> {
            CardAuthorization authorization = cardAuthorizationRepository.findByReference(response.authorizationReference())
                    .orElseThrow();

            BankTransaction savedTransaction = authorization.getPurchaseTransaction();

            FxInfo savedFxInfo = savedTransaction.getFxInfo();

            assertThat(savedFxInfo.getId())
                    .isEqualTo(authorization.getFxInfo().getId());

            assertThat(savedFxInfo.getLockId())
                    .isNull();

            assertThat(savedFxInfo.getRates())
                    .extracting(FxRate::getCurrencyContext, FxRate::getCurrency)
                    .containsExactlyInAnyOrder(
                            tuple(CurrencyContext.REQUEST, CurrencyCode.USD),
                            tuple(CurrencyContext.SOURCE, CurrencyCode.TRY),
                            tuple(CurrencyContext.DESTINATION, CurrencyCode.USD)
                    );

            assertThat(savedFxInfo.getRate(CurrencyContext.SOURCE))
                    .isEqualByComparingTo("40.00");

            assertThat(savedTransaction.getEntries())
                    .extracting(LedgerEntry::getDirection, LedgerEntry::getCurrency, LedgerEntry::getAmount)
                    .containsExactly(
                            tuple(EntryDirection.DEBIT, CurrencyCode.TRY, new BigDecimal("4000.00")),
                            tuple(EntryDirection.CREDIT, CurrencyCode.USD, new BigDecimal("100.00")),
                            tuple(EntryDirection.DEBIT, CurrencyCode.USD, new BigDecimal("100.00")),
                            tuple(EntryDirection.CREDIT, CurrencyCode.TRY, new BigDecimal("4000.00"))
                    );
        });
    }

    @Test
    void repeatedPurchaseWithSameIdempotencyKeyIsChargedOnlyOnce() throws Exception {
        CardPurchaseRequest request = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                "Coffee",
                "Test merchant"
        );

        MvcResult firstMvcResult = purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn();

        MvcResult secondMvcResult = purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn();

        CardAuthorizationResponse firstResponse = objectMapper.readValue(firstMvcResult.getResponse().getContentAsString(), CardAuthorizationResponse.class);
        CardAuthorizationResponse secondResponse = objectMapper.readValue(secondMvcResult.getResponse().getContentAsString(), CardAuthorizationResponse.class);

        assertThat(secondResponse)
                .isEqualTo(firstResponse);

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("9750.00");

        assertThat(bankTransactionRepository.count())
                .isOne();

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(2);

        assertThat(cardPurchaseDetailsRepository.count())
                .isOne();

        assertThat(idempotencyRecordRepository.count())
                .isOne();
    }

    @Test
    void replayAfterCardIsFrozenReturnsOriginalPurchaseButNewPurchasesAreRejected() throws Exception {
        CardPurchaseRequest request = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                "Coffee",
                "Test merchant"
        );

        MvcResult firstMvcResult = purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn();

        mockMvc.perform(patch("/api/debit-cards/{cardReference}/status/{status}", "2".repeat(32), CardStatus.FROZEN.name())
                        .with(user(customer.getEmail())).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(CardStatus.FROZEN.name()));

        MvcResult replayMvcResult = purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn();

        CardAuthorizationResponse firstResponse = objectMapper.readValue(firstMvcResult.getResponse().getContentAsString(), CardAuthorizationResponse.class);
        CardAuthorizationResponse replayResponse = objectMapper.readValue(replayMvcResult.getResponse().getContentAsString(), CardAuthorizationResponse.class);

        assertThat(replayResponse)
                .isEqualTo(firstResponse);

        purchase("2".repeat(32), request, "5".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Card not active"))
                .andExpect(jsonPath("$.detail").value("Card must be active for purchase"));

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("9750.00");

        assertThat(bankTransactionRepository.count())
                .isOne();

        assertThat(idempotencyRecordRepository.count())
                .isOne();
    }

    @Test
    void replayAfterTheAccountIsFrozenReturnsTheOriginalPurchase() throws Exception {
        CardPurchaseRequest request = new CardPurchaseRequest(null, CurrencyCode.TRY, new BigDecimal("250.00"), null, "Test merchant");

        String firstBody = purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        freezeAndSave(account.getLedgerAccount());

        String replayBody = purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readValue(replayBody, CardAuthorizationResponse.class))
                .isEqualTo(objectMapper.readValue(firstBody, CardAuthorizationResponse.class));
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("9750.00");
    }

    @Test
    void frozenAccountIsReportedEvenWhenTheFxProviderIsDown() throws Exception {
        savedMerchantAccount("merchant@example.com", "98".repeat(7), "3".repeat(32), CurrencyCode.USD);
        freezeAndSave(account.getLedgerAccount());

        given(providerRateCache.getLatestRates())
                .willThrow(new FxProviderUnavailableException("Provider is down"));

        purchase("2".repeat(32), "98".repeat(7), "100.00", CurrencyCode.USD, "1".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));
    }

    @Test
    void paymentToAClosedMerchantAccountIsRejectedBeforeAnythingIsHeld() throws Exception {
        Account merchantAccount = savedMerchantAccount("merchant@example.com", "98".repeat(7), "3".repeat(32), CurrencyCode.TRY);
        Account merchantPayoutAccount = accountRepository.save(
                Account.createNew("97".repeat(7), "4".repeat(32), "merchant", AccountType.CURRENT, merchantAccount.getCustomer(), CurrencyCode.TRY));
        closeAndSave(merchantAccount, merchantPayoutAccount);

        purchase("2".repeat(32), "98".repeat(7), "100.00", CurrencyCode.TRY, "1".repeat(32))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"))
                .andExpect(jsonPath("$.detail").value("Merchant's account is closed"));

        assertThat(cardAuthorizationRepository.count()).isZero();
        assertThat(balanceOf(account.getAccountNumber())).isEqualByComparingTo("10000.00");
    }

    @Test
    void reusingIdempotencyKeyForDifferentPurchaseReturnsConflict() throws Exception {
        CardPurchaseRequest firstRequest = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                "Coffee",
                "Test merchant"
        );

        CardPurchaseRequest secondRequest = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("300.00"),
                "Coffee",
                "Test merchant"
        );

        purchase("2".repeat(32), firstRequest, "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());

        purchase("2".repeat(32), secondRequest, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"));

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("9750.00");

        assertThat(bankTransactionRepository.count())
                .isOne();

        assertThat(idempotencyRecordRepository.count())
                .isOne();
    }

    @Test
    void customerCannotPayWithAnotherCustomersCard() throws Exception {
        Customer otherCustomer = customerRepository.save(
                Customer.createNew(
                        "other@example.com",
                        "{bcrypt}password-hash",
                        "Grace Hopper"
                )
        );

        CardPurchaseRequest request = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                "Coffee",
                "Test merchant"
        );

        purchase("2".repeat(32), request, "1".repeat(32), otherCustomer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Card not found"));

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("10000.00");

        assertThat(bankTransactionRepository.count())
                .isZero();

        assertThat(idempotencyRecordRepository.count())
                .isZero();
    }

    @Test
    void inactiveCardCannotBeUsedForPurchase() throws Exception {
        String inactiveCardReference = "4".repeat(32);

        debitCardRepository.save(
                DebitCard.createNew(
                        inactiveCardReference,
                        "5678",
                        YearMonth.now(clock).plusYears(5),
                        YearMonth.now(clock),
                        account,
                        TestCardLimits.generous()
                )
        );

        CardPurchaseRequest request = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                "Coffee",
                "Test merchant"
        );

        purchase(inactiveCardReference, request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Card not active"));

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("10000.00");

        assertThat(bankTransactionRepository.count())
                .isZero();

        assertThat(idempotencyRecordRepository.count())
                .isZero();
    }

    @Test
    void purchaseExceedingBalanceIsRejectedWithoutPersistingAnything() throws Exception {
        CardPurchaseRequest request = new CardPurchaseRequest(
                null,
                CurrencyCode.TRY,
                new BigDecimal("20000.00"),
                "Too expensive",
                "Test merchant"
        );

        purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Insufficient funds"));

        assertThat(balanceOf(account.getAccountNumber()))
                .isEqualByComparingTo("10000.00");

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, CurrencyCode.TRY).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo("10000.00");

        assertThat(bankTransactionRepository.count())
                .isZero();

        assertThat(ledgerEntryRepository.count())
                .isZero();

        assertThat(cardPurchaseDetailsRepository.count())
                .isZero();

        assertThat(cardAuthorizationRepository.count())
                .isZero();

        assertThat(idempotencyRecordRepository.count())
                .isZero();
    }

    @Test
    void purchaseLineShowsTheMerchantOnlyInPayerHistoryAndNoCardDetails() throws Exception {
        Account merchantAccount = savedMerchantAccount("merchant@example.com", "98".repeat(7), "3".repeat(32), CurrencyCode.TRY);

        CardPurchaseRequest request = new CardPurchaseRequest(
                merchantAccount.getAccountNumber(),
                CurrencyCode.TRY,
                new BigDecimal("250.00"),
                "Coffee",
                "Test merchant"
        );

        transactionReferenceOf(purchase("2".repeat(32), request, "1".repeat(32), customer.getEmail()));

        mockMvc.perform(get("/api/transactions")
                        .param("type", "CARD_PURCHASE")
                        .with(user(customer.getEmail())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.content[0].transactionType").value("CARD_PURCHASE"))
                .andExpect(jsonPath("$.content[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.content[0].appliedAmount").value(250.00))
                .andExpect(jsonPath("$.content[0].merchantName").value("Test merchant"))
                .andExpect(jsonPath("$.content[0].cardReference").doesNotExist())
                .andExpect(jsonPath("$.content[0].cardLastFourDigits").doesNotExist());

        mockMvc.perform(get("/api/transactions")
                        .param("type", "CARD_PURCHASE")
                        .with(user("merchant@example.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].accountNumber").value(merchantAccount.getAccountNumber()))
                .andExpect(jsonPath("$.content[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.content[0].requestedAmount").value(250.00))
                .andExpect(jsonPath("$.content[0].refunded").value(false))
                .andExpect(jsonPath("$.content[0].merchantName").doesNotExist())
                .andExpect(jsonPath("$.content[0].cardReference").doesNotExist())
                .andExpect(jsonPath("$.content[0].cardLastFourDigits").doesNotExist());
    }

    @Test
    void purchaseThatConvertsToZeroOnTheCardAccountIsRejected() throws Exception {
        savedMerchantAccount("merchant@example.com", "98".repeat(7), "3".repeat(32), CurrencyCode.USD);

        // 1 USD = 0.001 TRY, so 0.01 USD holds 0.00 TRY
        given(providerRateCache.getLatestRates())
                .willReturn(usdBasedRates("0.001"));

        purchase("2".repeat(32), "98".repeat(7), "0.01", CurrencyCode.USD, "1".repeat(32))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Amount too small"))
                .andExpect(jsonPath("$.detail").value("The converted amount is too small to represent in TRY"));

        assertThat(cardAuthorizationRepository.count()).isZero();
    }

    @Test
    void captureThatConvertsToZeroForTheMerchantIsRejected() throws Exception {
        Account merchantAccount = savedMerchantAccount("merchant@example.com", "98".repeat(7), "3".repeat(32), CurrencyCode.USD);

        given(providerRateCache.getLatestRates())
                .willReturn(usdBasedRates("40.00"));

        CardAuthorizationResponse authorization = authorizationOf(
                purchase("2".repeat(32), "98".repeat(7), "100.00", CurrencyCode.TRY, "1".repeat(32)));

        capture("98".repeat(7), authorization.authorizationReference(), "0.01", "2".repeat(32), "merchant@example.com")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Amount too small"))
                .andExpect(jsonPath("$.detail").value("The converted amount is too small to represent in USD"));

        assertThat(cardAuthorizationRepository.findByReference(authorization.authorizationReference()).orElseThrow().getStatus())
                .isSameAs(CardAuthorizationStatus.AUTHORIZED);

        assertThat(balanceOf(merchantAccount.getAccountNumber()))
                .isEqualByComparingTo("0.00");
    }
}
