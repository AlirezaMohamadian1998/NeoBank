package com.neobank.neobank.transaction.withdrawal;

import com.neobank.neobank.internalaccount.InternalAccountFixtures;
import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountNotFoundException;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxProviderRates;
import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.idempotency.IdempotencyRecord;
import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.CurrencyContext;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.FxInfo;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionStatus;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalResponse;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class WithdrawalApiIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Test
    void authenticatedCustomerCanWithdrawFromOwnedAccount() throws Exception {
        creditAndSave(account, new BigDecimal("1000.00"));

        WithdrawalRequest request = new WithdrawalRequest(new BigDecimal("500.00"), "Test", CurrencyCode.TRY, null);

        MvcResult withdrawMvcResult = withdraw(account.getAccountNumber(), request, IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.transactionReference").value(matchesPattern("^[0-9a-f]{32}$")))
                .andExpect(jsonPath("$.entryReference").value(matchesPattern("^[0-9a-f]{32}$")))
                .andExpect(jsonPath("$.transactionType").value(TransactionType.WITHDRAWAL.name()))
                .andExpect(jsonPath("$.accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.amount").value(500.00))
                .andExpect(jsonPath("$.currency").value(CurrencyCode.TRY.name()))
                .andExpect(jsonPath("$.balanceAfter").value(500.00))
                .andExpect(jsonPath("$.note").value(request.note()))
                .andExpect(jsonPath("$.createdAt").exists())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.account").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.bankTransaction").doesNotHaveJsonPath())
                .andReturn();

        getAccount(account.getAccountNumber(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(500.00));

        WithdrawalResponse response = objectMapper.readValue(withdrawMvcResult.getResponse().getContentAsString(), WithdrawalResponse.class);

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(2);

        assertThat(bankTransactionRepository.count())
                .isEqualTo(1);

        Account savedAccount = accountRepository.findByAccountNumberAndCustomer_Email(
                        account.getAccountNumber(),
                        customer.getEmail())
                .orElseThrow(() -> new AccountNotFoundException());

        BankTransaction transaction = bankTransactionRepository.findAll().getFirst();
        var entry = ledgerEntryRepository
                .findAll()
                .stream()
                .filter(e -> e.getDirection() == EntryDirection.DEBIT)
                .findFirst()
                .orElseThrow();

        assertThat(response.transactionReference())
                .isEqualTo(transaction.getReference());
        assertThat(response.transactionType())
                .isEqualTo(transaction.getTransactionType());
        assertThat(response.balanceAfter())
                .isEqualByComparingTo(savedAccount.getBalance());
        assertThat(response.createdAt())
                .isNotNull();

        assertThat(transaction.getTransactionType())
                .isSameAs(TransactionType.WITHDRAWAL);
        assertThat(transaction.getStatus())
                .isSameAs(TransactionStatus.COMPLETED);
        assertThat(transaction.getRequestedAmount())
                .isEqualByComparingTo(request.amount());
        assertThat(transaction.getRequestedCurrency())
                .isSameAs(savedAccount.getCurrency());
        assertThat(transaction.getNote())
                .isEqualTo(response.note());
        assertThat(transaction.getReference())
                .isEqualTo(response.transactionReference());
        assertThat(transaction.getCreatedAt())
                .isNotNull();
        assertThat(transaction.getId())
                .isNotNull();
        assertThat(transaction.getUpdatedAt())
                .isNotNull();

        assertThat(entry.getAmount())
                .isEqualByComparingTo(response.amount());
        assertThat(entry.getReference())
                .isEqualTo(response.entryReference());
        assertThat(entry.getBalanceAfter())
                .isEqualByComparingTo(savedAccount.getBalance());
        assertThat(entry.getLedgerAccount().getId())
                .isEqualTo(savedAccount.getLedgerAccount().getId());
        assertThat(entry.getBankTransaction().getId())
                .isEqualTo(transaction.getId());
        assertThat(entry.getCurrency())
                .isSameAs(savedAccount.getCurrency());
        assertThat(entry.getDirection())
                .isSameAs(EntryDirection.DEBIT);
        assertThat(entry.getCreatedAt())
                .isNotNull();
        assertThat(entry.getId())
                .isNotNull();
        assertThat(entry.getUpdatedAt())
                .isNotNull();

        IdempotencyRecord idempotencyRecord = idempotencyRecordRepository.findAll().getFirst();
        assertThat(idempotencyRecord.getIdempotencyKey())
                .isEqualTo(IDEMPOTENCY_KEY);
        assertThat(idempotencyRecord.getResultReference())
                .isEqualTo(transaction.getReference());
        assertThat(idempotencyRecord.getCustomer().getId())
                .isEqualTo(customer.getId());
    }

    @Test
    void authenticatedCustomerCanWithdrawDifferentCurrencyFromOwnedAccount() throws Exception {
        creditAndSave(account, new BigDecimal("41000"));

        FxProviderRates providerRates = new FxProviderRates(
                "test-provider",
                CurrencyCode.USD,
                Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.EUR, new BigDecimal("0.85"),
                        CurrencyCode.GBP, new BigDecimal("0.75"),
                        CurrencyCode.TRY, new BigDecimal("40.00")
                ),
                Instant.now()
        );

        given(providerRateCache.getLatestRates())
                .willReturn(providerRates);

        FxRateLockResponse fxRateResponse = fxRateService.createRateLock(CurrencyCode.USD, customer.getEmail());

        WithdrawalRequest request = new WithdrawalRequest(
                new BigDecimal("1000.00"),
                "Test",
                CurrencyCode.USD,
                fxRateResponse.lockId()
        );

        MvcResult mvcResult = withdraw(account.getAccountNumber(), request, IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.transactionReference").isNotEmpty())
                .andExpect(jsonPath("$.entryReference").isNotEmpty())
                .andExpect(jsonPath("$.transactionType").isNotEmpty())
                .andExpect(jsonPath("$.accountNumber").isNotEmpty())
                .andExpect(jsonPath("$.amount").isNotEmpty())
                .andExpect(jsonPath("$.currency").isNotEmpty())
                .andExpect(jsonPath("$.balanceAfter").isNotEmpty())
                .andExpect(jsonPath("$.note").isNotEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.id").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.version").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.account").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.customer").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.ledgerAccount").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.bankTransaction").doesNotHaveJsonPath())
                .andReturn();

        getAccount(account.getAccountNumber(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(1000.00));

        WithdrawalResponse response = objectMapper.readValue(mvcResult.getResponse().getContentAsString(), WithdrawalResponse.class);

        Account savedAccount = accountRepository.findByAccountNumberAndCustomer_Email(account.getAccountNumber(), customer.getEmail())
                .orElseThrow();

        InternalAccount internalAccount = internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.SETTLEMENT, request.requestedCurrency())
                .orElseThrow();

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccount.getLedgerAccount()))
                .isEqualByComparingTo(new BigDecimal("9000"));

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.USD).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo(new BigDecimal("-1000.00"));

        assertThat(InternalAccountFixtures.projectedBalance(jdbcTemplate, internalAccountRepository.findByPurposeAndCurrency(InternalAccountPurpose.FX_CLEARING, CurrencyCode.TRY).orElseThrow().getLedgerAccount()))
                .isEqualByComparingTo(new BigDecimal("40000.00"));

        assertThat(bankTransactionRepository.count())
                .isOne();

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(4);

        BankTransaction savedTransaction = bankTransactionRepository.findAll().getFirst();

        LedgerEntry savedEntry = ledgerEntryRepository
                .findAll()
                .stream()
                .filter(entry -> entry.getDirection() == EntryDirection.DEBIT)
                .filter(entry -> entry.getLedgerAccount().getId().equals(savedAccount.getLedgerAccount().getId()))
                .findFirst()
                .orElseThrow();

        assertThat(response.transactionReference())
                .isEqualTo(savedTransaction.getReference());

        assertThat(response.entryReference())
                .isEqualTo(savedEntry.getReference());

        assertThat(response.transactionType())
                .isEqualTo(savedTransaction.getTransactionType());

        assertThat(response.accountNumber())
                .isEqualTo(savedAccount.getAccountNumber());

        assertThat(response.amount())
                .isEqualByComparingTo(savedEntry.getAmount());

        assertThat(response.currency())
                .isSameAs(savedEntry.getCurrency());

        assertThat(response.balanceAfter())
                .isEqualByComparingTo(savedEntry.getBalanceAfter());

        assertThat(response.note())
                .isEqualTo(request.note());

        assertThat(response.createdAt())
                .isEqualTo(savedTransaction.getCreatedAt());

        assertThat(savedTransaction.getTransactionType())
                .isSameAs(TransactionType.WITHDRAWAL);

        assertThat(savedTransaction.getStatus())
                .isSameAs(TransactionStatus.COMPLETED);

        assertThat(savedTransaction.getRequestedAmount())
                .isEqualByComparingTo(request.amount());

        assertThat(savedTransaction.getRequestedCurrency())
                .isSameAs(request.requestedCurrency());

        assertThat(savedTransaction.getNote())
                .isEqualTo(response.note());

        assertThat(savedTransaction.getId())
                .isNotNull();

        assertThat(savedTransaction.getUpdatedAt())
                .isNotNull();

        transactionTemplate.executeWithoutResult(status -> {
            FxInfo savedFxInfo = bankTransactionRepository.findById(savedTransaction.getId())
                    .orElseThrow()
                    .getFxInfo();

            assertThat(savedFxInfo.getLockId())
                    .isEqualTo(fxRateResponse.lockId());

            assertThat(savedFxInfo.getRates().size())
                    .isEqualTo(3);

            assertThat(savedFxInfo.getRate(CurrencyContext.REQUEST))
                    .isEqualByComparingTo(BigDecimal.ONE);

            assertThat(savedFxInfo.getRate(CurrencyContext.DESTINATION))
                    .isEqualByComparingTo(BigDecimal.ONE);

            assertThat(savedFxInfo.getRate(CurrencyContext.SOURCE))
                    .isEqualByComparingTo(new BigDecimal("40.00"));
        });

        assertThat(savedEntry.getAmount())
                .isEqualByComparingTo(
                        request.amount()
                                .multiply(fxRateResponse.rates().get(account.getCurrency()))
                                .setScale(2, RoundingMode.HALF_EVEN)
                );

        assertThat(savedEntry.getBalanceAfter())
                .isEqualByComparingTo(savedAccount.getBalance());

        assertThat(savedEntry.getLedgerAccount().getId())
                .isEqualTo(savedAccount.getLedgerAccount().getId());

        assertThat(savedEntry.getBankTransaction().getId())
                .isEqualTo(savedTransaction.getId());

        assertThat(savedEntry.getCurrency())
                .isSameAs(savedAccount.getCurrency());

        assertThat(savedEntry.getCreatedAt())
                .isNotNull();

        assertThat(savedEntry.getId())
                .isNotNull();

        assertThat(savedEntry.getUpdatedAt())
                .isNotNull();
    }

    @Test
    void customerCannotWithdrawFromAnotherCustomersAccount() throws Exception {
        Customer customer2 = Customer.createNew(
                "customer2@example.com",
                "{bcrypt}password-encoded",
                "Lovelace Ada"
        );
        customerRepository.save(customer2);

        WithdrawalRequest request = new WithdrawalRequest(new BigDecimal("1000.00"), "Test", CurrencyCode.TRY, null);

        withdraw(account.getAccountNumber(), request, IDEMPOTENCY_KEY, customer2.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Account not found"))
                .andExpect(jsonPath("$.title").value("Account not found"))
                .andExpect(jsonPath("$.instance").value("/api/accounts/12345678900987/withdrawals"))
                .andExpect(jsonPath("$.status").value(404));

        getAccount(account.getAccountNumber(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.balance").value(0.00));

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(0);
        assertThat(bankTransactionRepository.count())
                .isEqualTo(0);
    }

    @Test
    void customerCannotWithdrawMoreThanOnceWithSameIdempotencyKeyAndSameRequest() throws Exception {
        creditAndSave(account, new BigDecimal("1000.00"));

        WithdrawalRequest request = new WithdrawalRequest(new BigDecimal("500.00"), "Test", CurrencyCode.TRY, null);

        String firstResponse = withdraw(account.getAccountNumber(), request, IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();

        String secondResponse = withdraw(account.getAccountNumber(), request, IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn().getResponse().getContentAsString();

        getAccount(account.getAccountNumber(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.balance").value(500.00));

        assertThat(firstResponse)
                .isEqualTo(secondResponse);

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(2);

        assertThat(bankTransactionRepository.count())
                .isEqualTo(1);

        assertThat(idempotencyRecordRepository.count())
                .isEqualTo(1);
    }

    @Test
    void customerCannotUseTheSameIdempotencyKeyForDifferentWithdrawalRequests() throws Exception {
        creditAndSave(account, new BigDecimal("1000.00"));

        WithdrawalRequest request1 = new WithdrawalRequest(new BigDecimal("500.00"), "Test", CurrencyCode.TRY, null);
        WithdrawalRequest request2 = new WithdrawalRequest(new BigDecimal("250.00"), "Test", CurrencyCode.TRY, null);

        withdraw(account.getAccountNumber(), request1, IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.balanceAfter").value(500.00));

        withdraw(account.getAccountNumber(), request2, IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("request hash mismatch"))
                .andExpect(jsonPath("$.title").value("Idempotency Conflict"))
                .andExpect(jsonPath("$.instance").value("/api/accounts/%s/withdrawals".formatted(account.getAccountNumber())))
                .andExpect(jsonPath("$.status").value(409));

        getAccount(account.getAccountNumber(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.balance").value(500.00));

        assertThat(ledgerEntryRepository.count())
                .isEqualTo(2);

        assertThat(bankTransactionRepository.count())
                .isEqualTo(1);

        assertThat(idempotencyRecordRepository.count())
                .isEqualTo(1);
    }

    @Test
    void withdrawalThatConvertsToZeroIsRejected() throws Exception {
        Account usdAccount = accountRepository.save(
                TestFixtures.currentAccount("55555555555555", "e".repeat(32), customer, CurrencyCode.USD));
        creditAndSave(usdAccount, new BigDecimal("10.00"));
        given(providerRateCache.getLatestRates()).willReturn(new FxProviderRates(
                "test-provider",
                CurrencyCode.USD,
                Map.of(
                        CurrencyCode.USD, BigDecimal.ONE,
                        CurrencyCode.EUR, new BigDecimal("0.85"),
                        CurrencyCode.GBP, new BigDecimal("0.75"),
                        CurrencyCode.TRY, new BigDecimal("40.00")
                ),
                Instant.now()
        ));
        String lockId = fxRateService.createRateLock(CurrencyCode.TRY, customer.getEmail()).lockId();

        withdraw(usdAccount.getAccountNumber(), new WithdrawalRequest(new BigDecimal("0.01"), "Tiny", CurrencyCode.TRY, lockId), IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Amount too small"))
                .andExpect(jsonPath("$.detail").value("The converted amount is too small to represent in USD"));

        assertThat(bankTransactionRepository.count()).isZero();
        getAccount(usdAccount.getAccountNumber(), customer.getEmail())
                .andExpect(jsonPath("$.balance").value(10.00));
    }
}
