package com.neobank.neobank.card.payment;

import com.neobank.neobank.card.debit.DebitCard;
import com.neobank.neobank.card.support.TestCardLimits;
import com.neobank.neobank.shared.PostgresTestContainerConfiguration;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.TransactionIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("integration")
@Import(PostgresTestContainerConfiguration.class)
class CardAuthorizationPersistenceIntegrationTest extends TransactionIntegrationTestSupport {

    private static final String REFERENCE = "d".repeat(32);

    private static final Instant EXPIRES_AT = Instant.parse("2026-03-08T10:00:00Z");

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void authorize() {
        creditAndSave(account, new BigDecimal("100.00"));

        transactionTemplate.executeWithoutResult(status -> {
            DebitCard card = debitCardRepository.save(DebitCard.createNew(
                    "c".repeat(32), "1234", YearMonth.of(2030, 1), YearMonth.of(2026, 3),
                    accountRepository.findById(account.getId()).orElseThrow(), TestCardLimits.generous()));

            cardAuthorizationRepository.save(CardAuthorization.createNew(
                    REFERENCE, card, ledgerAccountRepository.findById(internalAccountTRY.getLedgerAccount().getId()).orElseThrow(),
                    "Coffee Shop", "Latte", new BigDecimal("80.00"), CurrencyCode.TRY, null, EXPIRES_AT));
        });
    }

    @Test
    void authorizationAndItsHoldArePersisted() {
        transactionTemplate.executeWithoutResult(status -> {
            CardAuthorization authorization = cardAuthorizationRepository.findAndLockByReference(REFERENCE).orElseThrow();

            assertThat(authorization.getStatus()).isEqualTo(CardAuthorizationStatus.AUTHORIZED);
            assertThat(authorization.getAmount()).isEqualByComparingTo("80.00");
            assertThat(authorization.getHeldAmount()).isEqualByComparingTo("80.00");
            assertThat(authorization.getNote()).isEqualTo("Latte");
            assertThat(authorization.getExpiresAt()).isEqualTo(EXPIRES_AT);
            assertThat(authorization.getPurchaseTransaction()).isNull();
            assertThat(authorization.getCard().getLinkedLedgerAccount().getHeldAmount()).isEqualByComparingTo("80.00");
        });
    }

    @Test
    void releasedHoldIsPersisted() {
        transactionTemplate.executeWithoutResult(status ->
                cardAuthorizationRepository.findAndLockByReference(REFERENCE).orElseThrow().release());

        assertThat(ledgerAccountRepository.findById(account.getLedgerAccount().getId()).orElseThrow().getHeldAmount())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void databaseRejectsACapturedAuthorizationWithoutAPurchase() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE card_authorizations SET status = 'CAPTURED' WHERE reference = ?", REFERENCE))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_card_authorizations_purchase_iff_captured");
    }
}
