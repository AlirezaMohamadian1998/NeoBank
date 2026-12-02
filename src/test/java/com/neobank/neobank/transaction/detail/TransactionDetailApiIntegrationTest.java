package com.neobank.neobank.transaction.detail;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.account.AccountType;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.creditaccount.CreditStatement;
import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.fx.FxProviderRates;
import com.neobank.neobank.fx.dto.FxRateLockResponse;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.BankTransaction;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.TransactionType;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.deposit.dto.DepositResponse;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferResponse;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransactionDetailApiIntegrationTest extends TransactionApiIntegrationTestSupport {

    @Test
    void depositDetailShowsTheCustomersEntryWithoutFx() throws Exception {
        DepositResponse deposit = depositToAccount(new BigDecimal("120.00"), "salary");

        getTransaction(deposit.transactionReference(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary").doesNotExist())
                .andExpect(jsonPath("$.transactionReference").value(deposit.transactionReference()))
                .andExpect(jsonPath("$.transactionType").value("DEPOSIT"))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.note").value("salary"))
                .andExpect(jsonPath("$.requestedAmount").value(120.00))
                .andExpect(jsonPath("$.requestedCurrency").value("TRY"))
                .andExpect(jsonPath("$.fx").doesNotExist())
                .andExpect(jsonPath("$.counterparty").doesNotExist())
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].entryReference").value(deposit.entryReference()))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.entries[0].amount").value(120.00))
                .andExpect(jsonPath("$.entries[0].currency").value("TRY"))
                .andExpect(jsonPath("$.entries[0].balanceAfter").value(120.00));
    }

    @Test
    void detailWithoutANoteLeavesTheNoteOut() throws Exception {
        DepositResponse deposit = depositToAccount(new BigDecimal("120.00"), null);

        getTransaction(deposit.transactionReference(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note").doesNotExist());
    }

    @Test
    void ownAccountTransferShowsBothEntriesAndTheDestinationAsCounterparty() throws Exception {
        Account savings = accountRepository.save(Account.createNew(
                "12345678900988",
                "7f3c8a21d9e64b5fa2c17e9084bd6a39",
                "Savings",
                AccountType.SAVINGS,
                customer,
                CurrencyCode.TRY
        ));
        creditAndSave(account, new BigDecimal("500.00"));

        TransferResponse transfer = transferFromAccount(new TransferRequest(
                new BigDecimal("100.00"),
                savings.getAccountNumber(),
                null,
                CurrencyCode.TRY,
                null
        ));

        getTransaction(transfer.transactionReference(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(2))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.entries[0].balanceAfter").value(400.00))
                .andExpect(jsonPath("$.entries[1].accountNumber").value(savings.getAccountNumber()))
                .andExpect(jsonPath("$.entries[1].direction").value("CREDIT"))
                .andExpect(jsonPath("$.entries[1].balanceAfter").value(100.00))
                .andExpect(jsonPath("$.counterparty.accountNumber").value(savings.getAccountNumber()))
                .andExpect(jsonPath("$.counterparty.fullName").value("Ada Lovelace"));
    }

    @Test
    void crossCurrencyTransferShowsTheStoredRatesAndEachSideSeesItsOwnEntryAndTheOtherParty() throws Exception {
        Customer recipient = customerRepository.save(Customer.createNew(
                "recipient@example.com",
                "{bcrypt}encoded-password",
                "Grace Hopper"
        ));
        Account recipientAccount = accountRepository.save(Account.createNew(
                "98765432100123",
                "8f3c8a21d9e64b5fa2c17e9084bd6a32",
                "Target Account",
                AccountType.CURRENT,
                recipient,
                CurrencyCode.EUR
        ));
        creditAndSave(account, new BigDecimal("25000.00"));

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
        FxRateLockResponse lock = fxRateService.createRateLock(CurrencyCode.USD, customer.getEmail());

        TransferResponse transfer = transferFromAccount(new TransferRequest(
                new BigDecimal("500.00"),
                recipientAccount.getAccountNumber(),
                null,
                CurrencyCode.USD,
                lock.lockId()
        ));

        getTransaction(transfer.transactionReference(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestedAmount").value(500.00))
                .andExpect(jsonPath("$.requestedCurrency").value("USD"))
                .andExpect(jsonPath("$.fx.sourceCurrency").value("TRY"))
                .andExpect(jsonPath("$.fx.sourceRate").value(40.0))
                .andExpect(jsonPath("$.fx.destinationCurrency").value("EUR"))
                .andExpect(jsonPath("$.fx.destinationRate").value(0.85))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"))
                .andExpect(jsonPath("$.entries[0].amount").value(20000.00))
                .andExpect(jsonPath("$.counterparty.accountNumber").value(recipientAccount.getAccountNumber()))
                .andExpect(jsonPath("$.counterparty.fullName").value("Grace Hopper"));

        getTransaction(transfer.transactionReference(), recipient.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(recipientAccount.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("CREDIT"))
                .andExpect(jsonPath("$.entries[0].amount").value(425.00))
                .andExpect(jsonPath("$.counterparty.accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.counterparty.fullName").value("Ada Lovelace"));
    }

    @Test
    void creditCardInterestAndLateFeeShowTheStatementThatChargedThem() throws Exception {
        CreditAccount creditAccount = creditAccountRepository.save(CreditAccount.createNew(
                "55555555555555",
                "5".repeat(32),
                customer,
                CurrencyCode.TRY,
                new BigDecimal("1000.00"),
                new BigDecimal("0.2499"),
                LocalDate.of(2026, 1, 15)
        ));

        BankTransaction interest = savedCreditCardCharge(creditAccount, TransactionType.CREDIT_CARD_INTEREST, "12.34", "a");
        BankTransaction lateFee = savedCreditCardCharge(creditAccount, TransactionType.CREDIT_CARD_LATE_FEE, "25.00", "d");

        CreditStatement statement = CreditStatement.createNew(
                "e".repeat(32),
                creditAccount,
                LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 2, 15),
                LocalDate.of(2026, 3, 10),
                new BigDecimal("0.00"),
                new BigDecimal("500.00"),
                new BigDecimal("250.00"),
                new BigDecimal("12.34"),
                new BigDecimal("50.00"),
                interest
        );
        statement.chargeLateFee(lateFee);
        creditStatementRepository.save(statement);

        getTransaction(interest.getReference(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("CREDIT_CARD_INTEREST"))
                .andExpect(jsonPath("$.statementReference").value(statement.getStatementReference()))
                .andExpect(jsonPath("$.entries.length()").value(1))
                .andExpect(jsonPath("$.entries[0].accountNumber").value(creditAccount.getAccountNumber()))
                .andExpect(jsonPath("$.entries[0].direction").value("DEBIT"));

        getTransaction(lateFee.getReference(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionType").value("CREDIT_CARD_LATE_FEE"))
                .andExpect(jsonPath("$.statementReference").value(statement.getStatementReference()));
    }

    @Test
    void anotherCustomersTransactionIsNotFound() throws Exception {
        DepositResponse deposit = depositToAccount(new BigDecimal("120.00"), null);

        getTransaction(deposit.transactionReference(), "someone-else@example.com")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Transaction not found"));
    }

    @Test
    void unknownTransactionIsNotFound() throws Exception {
        getTransaction("d".repeat(32), customer.getEmail())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Transaction not found"));
    }

    @Test
    void malformedTransactionReferenceIsRejected() throws Exception {
        getTransaction("not-a-reference", customer.getEmail())
                .andExpect(status().isBadRequest());
    }

    @Test
    void unauthenticatedRequestIsRejected() throws Exception {
        mockMvc.perform(get("/api/transactions/{transactionReference}", "d".repeat(32)))
                .andExpect(status().isUnauthorized());
    }

    private BankTransaction savedCreditCardCharge(CreditAccount creditAccount, TransactionType type, String amount, String referenceDigit) {
        BankTransaction charge = BankTransaction.createNew(
                new BigDecimal(amount),
                CurrencyCode.TRY,
                type,
                referenceDigit.repeat(32),
                null
        );
        charge.addEntry(referenceDigit.repeat(31) + "1", new BigDecimal(amount), new BigDecimal(amount), EntryDirection.DEBIT, creditAccount.getLedgerAccount());
        charge.addEntry(referenceDigit.repeat(31) + "2", new BigDecimal(amount), new BigDecimal("10000.00").add(new BigDecimal(amount)), EntryDirection.CREDIT, internalAccountTRY.getLedgerAccount());
        charge.complete();

        return bankTransactionRepository.save(charge);
    }

    private DepositResponse depositToAccount(BigDecimal amount, String note) throws Exception {
        String body = deposit(account.getAccountNumber(), new DepositRequest(amount, note, CurrencyCode.TRY, null), IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readValue(body, DepositResponse.class);
    }

    private TransferResponse transferFromAccount(TransferRequest request) throws Exception {
        String body = transfer(account.getAccountNumber(), request, IDEMPOTENCY_KEY, customer.getEmail())
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readValue(body, TransferResponse.class);
    }

    private ResultActions getTransaction(String transactionReference, String email) throws Exception {
        return mockMvc.perform(get("/api/transactions/{transactionReference}", transactionReference)
                .with(jwt().jwt(jwt -> jwt.subject(email))));
    }
}
