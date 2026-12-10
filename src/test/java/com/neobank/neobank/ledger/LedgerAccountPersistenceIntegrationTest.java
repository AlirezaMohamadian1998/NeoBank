package com.neobank.neobank.ledger;

import com.neobank.neobank.internalaccount.InternalAccount;
import com.neobank.neobank.internalaccount.InternalAccountPurpose;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("integration")
@Import(PostgresTestContainerConfiguration.class)
class LedgerAccountPersistenceIntegrationTest extends TransactionIntegrationTestSupport {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void boundsAndNegativeBalanceArePersistedWithoutAMinimumBalance() {
        LedgerAccount ledgerAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                null,
                new BigDecimal("500.00")
        );
        ledgerAccount.credit(new BigDecimal("25.00"));

        LedgerAccount saved = ledgerAccountRepository.save(ledgerAccount);

        LedgerAccount reloaded = ledgerAccountRepository.findById(saved.getId()).orElseThrow();

        assertThat(reloaded.getMinBalance()).isNull();
        assertThat(reloaded.getMaxBalance()).isEqualByComparingTo(new BigDecimal("500.00"));
        assertThat(reloaded.getBalance()).isEqualByComparingTo(new BigDecimal("-25.00"));
    }

    @Test
    void databaseRejectsABalanceBelowTheMinimumBalance() {
        LedgerAccount saved = ledgerAccountRepository.save(LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.ASSET,
                CurrencyCode.TRY,
                BigDecimal.ZERO,
                null
        ));

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE ledger_accounts SET balance = -1.00 WHERE id = ?",
                saved.getId()
        ))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_ledger_accounts_balance_not_below_min");

        assertThat(ledgerAccountRepository.findById(saved.getId()).orElseThrow().getBalance())
                .isEqualByComparingTo(new BigDecimal("0.00"));
    }

    @Test
    void migrationGivesSeededInternalLedgersAZeroMinimumBalance() {
        Integer seeded = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM internal_accounts WHERE internal_account_purpose <> 'FX_CLEARING'", Integer.class);

        Integer withZeroMinimum = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM internal_accounts ia JOIN ledger_accounts la ON la.id = ia.ledger_account_id "
                        + "WHERE ia.internal_account_purpose <> 'FX_CLEARING' AND la.min_balance = 0 AND la.max_balance IS NULL",
                Integer.class);

        assertThat(seeded).isPositive();
        assertThat(withZeroMinimum).isEqualTo(seeded);
    }

    @Test
    void incomeLedgerAccountBacksInterestIncomeInternalAccount() {
        LedgerAccount ledgerAccount = LedgerAccount.createNew(
                "abcdef0123456789abcdef0123456789",
                LedgerAccountType.INCOME,
                CurrencyCode.EUR,
                BigDecimal.ZERO,
                null
        );
        ledgerAccount.credit(new BigDecimal("3.21"));

        InternalAccount saved = internalAccountRepository.save(
                InternalAccount.createNew(InternalAccountPurpose.INTEREST_INCOME, ledgerAccount)
        );

        InternalAccount reloaded = internalAccountRepository
                .findByPurposeAndCurrency(InternalAccountPurpose.INTEREST_INCOME, CurrencyCode.EUR)
                .orElseThrow();

        assertThat(reloaded.getId()).isEqualTo(saved.getId());
        assertThat(reloaded.getLedgerAccount().getType()).isEqualTo(LedgerAccountType.INCOME);
        assertThat(reloaded.getBalance()).isEqualByComparingTo(new BigDecimal("3.21"));
    }
}
