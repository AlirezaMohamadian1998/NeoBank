package com.neobank.neobank.account;

import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.support.TestFixtures;
import com.neobank.neobank.transaction.TransactionApiIntegrationTestSupport;
import com.neobank.neobank.transaction.deposit.dto.DepositRequest;
import com.neobank.neobank.transaction.transfer.dto.TransferRequest;
import com.neobank.neobank.transaction.withdrawal.dto.WithdrawalRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AccountClosedIntegrationTest extends TransactionApiIntegrationTestSupport {

    private Account payoutAccount;

    @BeforeEach
    void closeTheAccount() {
        payoutAccount = accountRepository.save(
                TestFixtures.currentAccount("12345678900988", "c".repeat(32), customer, CurrencyCode.TRY));
        creditAndSave(payoutAccount, new BigDecimal("1000.00"));

        closeAndSave(account, payoutAccount);
    }

    @Test
    void closedAccountIsStillListedWithItsPayoutAccount() throws Exception {
        getAccount(account.getAccountNumber(), customer.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.payoutAccountNumber").value(payoutAccount.getAccountNumber()));

        getAccount(payoutAccount.getAccountNumber(), customer.getEmail())
                .andExpect(jsonPath("$.payoutAccountNumber").doesNotExist());
    }

    @Test
    void transferToAClosedAccountIsRejected() throws Exception {
        transfer(payoutAccount.getAccountNumber(), new TransferRequest(new BigDecimal("10.00"), account.getAccountNumber(), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"))
                .andExpect(jsonPath("$.detail").value("Account is closed"));

        assertThat(balanceOf(payoutAccount)).isEqualByComparingTo("1000.00");
        assertThat(bankTransactionRepository.count()).isZero();
    }

    @Test
    void closedAccountTakesNoDepositsAndGivesNoWithdrawals() throws Exception {
        deposit(account.getAccountNumber(), new DepositRequest(new BigDecimal("10.00"), null, CurrencyCode.TRY, null), "1".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));

        withdraw(account.getAccountNumber(), new WithdrawalRequest(new BigDecimal("10.00"), null, CurrencyCode.TRY, null), "2".repeat(32), customer.getEmail())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Account closed"));

        assertThat(bankTransactionRepository.count()).isZero();
    }

    @Test
    void closedAccountCannotBeFrozenOrUnfrozen() throws Exception {
        for(String action : new String[] {"freeze", "unfreeze"}) {
            mockMvc.perform(post("/api/accounts/{accountNumber}/{action}", account.getAccountNumber(), action)
                            .with(user(customer.getEmail())).with(csrf()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.title").value("Account closed"));
        }
    }

    private BigDecimal balanceOf(Account target) {
        return ledgerAccountRepository.findById(target.getLedgerAccount().getId()).orElseThrow().getBalance();
    }
}
