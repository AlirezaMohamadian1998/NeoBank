package com.neobank.neobank.account;

import com.neobank.neobank.customer.Customer;
import com.neobank.neobank.ledger.LedgerAccountStatus;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccountFreezeIntegrationTest extends TransactionApiIntegrationTestSupport {

    private Account otherAccount;

    @BeforeEach
    void fundTheAccounts() {
        creditAndSave(account, new BigDecimal("1000.00"));

        otherAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        creditAndSave(otherAccount, new BigDecimal("1000.00"));
    }

    @Test
    void ownerCanFreezeAndUnfreezeAnAccount() throws Exception {
        changeStatus(account.getAccountNumber(), LedgerAccountStatus.FROZEN, customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountNumber").value(account.getAccountNumber()))
                .andExpect(jsonPath("$.status").value("FROZEN"));

        getAccount(account.getAccountNumber(), customer.getEmail())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        changeStatus(account.getAccountNumber(), LedgerAccountStatus.ACTIVE, customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void frozenAccountRejectsWithdrawalsAndTransfersOut() throws Exception {
        freeze(account);

        withdraw(account.getAccountNumber(), new WithdrawalRequest(new BigDecimal("10.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        transfer(account.getAccountNumber(), new TransferRequest(new BigDecimal("10.00"), otherAccount.getAccountNumber(), null, CurrencyCode.TRY, null), "2".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account frozen"));

        assertThat(balanceOf(account)).isEqualByComparingTo("1000.00");
        assertThat(bankTransactionRepository.count()).isZero();
    }

    @Test
    void frozenAccountStillTakesDepositsAndIncomingTransfers() throws Exception {
        freeze(account);

        deposit(account.getAccountNumber(), new DepositRequest(new BigDecimal("100.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());

        transfer(otherAccount.getAccountNumber(), new TransferRequest(new BigDecimal("50.00"), account.getAccountNumber(), null, CurrencyCode.TRY, null), "2".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());

        assertThat(balanceOf(account)).isEqualByComparingTo("1150.00");
        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.FROZEN);
    }

    @Test
    void unfrozenAccountCanSendMoneyAgain() throws Exception {
        freeze(account);
        changeStatus(account.getAccountNumber(), LedgerAccountStatus.ACTIVE, customer.getEmail())
                .andExpect(status().isOk());

        withdraw(account.getAccountNumber(), new WithdrawalRequest(new BigDecimal("10.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isCreated());

        assertThat(balanceOf(account)).isEqualByComparingTo("990.00");
    }

    @Test
    void freezingAFrozenAccountOrUnfreezingAnActiveOneIsRejected() throws Exception {
        changeStatus(account.getAccountNumber(), LedgerAccountStatus.ACTIVE, customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Invalid account status transition"))
                .andExpect(jsonPath("$.detail").value("Only frozen accounts can be unfrozen"));

        freeze(account);

        changeStatus(account.getAccountNumber(), LedgerAccountStatus.FROZEN, customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Only active accounts can be frozen"));
    }

    @Test
    void closedCannotBeSetThroughTheStatusEndpoint() throws Exception {
        changeStatus(account.getAccountNumber(), LedgerAccountStatus.CLOSED, customer.getEmail())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Unsupported account status"));

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    @Test
    void anotherCustomersAccountIsNotFound() throws Exception {
        Customer stranger = customerRepository.save(Customer.createNew("stranger@example.com", "{bcrypt}encoded-password", "Grace Hopper"));

        changeStatus(account.getAccountNumber(), LedgerAccountStatus.FROZEN, stranger.getEmail())
                .andExpect(status().isNotFound());

        changeStatus("99999999999999", LedgerAccountStatus.FROZEN, customer.getEmail())
                .andExpect(status().isNotFound());

        assertThat(statusOf(account)).isEqualTo(LedgerAccountStatus.ACTIVE);
    }

    private ResultActions changeStatus(String accountNumber, LedgerAccountStatus status, String email) throws Exception {
        return mockMvc.perform(patch("/api/accounts/{accountNumber}/status/{status}", accountNumber, status.name())
                .with(jwt().jwt(jwt -> jwt.subject(email))));
    }

    private void freeze(Account target) throws Exception {
        changeStatus(target.getAccountNumber(), LedgerAccountStatus.FROZEN, customer.getEmail())
                .andExpect(status().isOk());
    }

    private LedgerAccountStatus statusOf(Account target) {
        return ledgerAccountRepository.findById(target.getLedgerAccount().getId()).orElseThrow().getStatus();
    }

    private BigDecimal balanceOf(Account target) {
        return ledgerAccountRepository.findById(target.getLedgerAccount().getId()).orElseThrow().getBalance();
    }
}
