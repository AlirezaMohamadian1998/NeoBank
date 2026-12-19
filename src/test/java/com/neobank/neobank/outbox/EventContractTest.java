package com.neobank.neobank.outbox;

import com.neobank.neobank.card.payment.CardAuthorizationReversalReason;
import com.neobank.neobank.card.payment.CardAuthorizationReversed;
import com.neobank.neobank.card.payment.CardAuthorized;
import com.neobank.neobank.creditaccount.statement.StatementIssued;
import com.neobank.neobank.creditaccount.statement.StatementPaymentReminder;
import com.neobank.neobank.customer.PasswordChanged;
import com.neobank.neobank.customer.PasswordResetRequested;
import com.neobank.neobank.customer.SignupRequested;
import com.neobank.neobank.ledger.InternalEntryPosted;
import com.neobank.neobank.ledger.TransactionCompleted;
import com.neobank.neobank.loan.InstallmentDueSoon;
import com.neobank.neobank.loan.collection.CollectionFailed;
import com.neobank.neobank.loan.collection.CollectionFailureReason;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.transfer.IncomingTransferReceived;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

// Each fixture pins an event version's JSON: an added field keeps the version, a renamed or removed one needs a new version
class EventContractTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void internalEntryPostedV1KeepsItsShape() throws IOException {
        assertKeepsShape("InternalEntryPosted.v1.json", new InternalEntryPosted(
                "1".repeat(32), "2".repeat(32), "3".repeat(32), EntryDirection.DEBIT, new BigDecimal("100.00"), CurrencyCode.TRY
        ));
    }

    @Test
    void incomingTransferReceivedV1KeepsItsShape() throws IOException {
        assertKeepsShape("IncomingTransferReceived.v1.json", new IncomingTransferReceived(
                "2".repeat(32), "grace@example.com", "Private Account", "0987", new BigDecimal("250.00"), CurrencyCode.EUR, "Ada Lovelace"
        ));
    }

    @Test
    void collectionFailedV1KeepsItsShape() throws IOException {
        assertKeepsShape("CollectionFailed.v1.json", new CollectionFailed(
                "4".repeat(32), "ada@example.com", LocalDate.of(2026, 2, 15), CollectionFailureReason.INSUFFICIENT_FUNDS,
                new BigDecimal("3466.95"), CurrencyCode.TRY, "Private Account", "0988"
        ));
    }

    @Test
    void signupRequestedV1KeepsItsShape() throws IOException {
        assertKeepsShape("SignupRequested.v1.json", new SignupRequested("ada@example.com"));
    }

    @Test
    void passwordResetRequestedV1KeepsItsShape() throws IOException {
        assertKeepsShape("PasswordResetRequested.v1.json", new PasswordResetRequested("ada@example.com"));
    }

    @Test
    void passwordChangedV1KeepsItsShape() throws IOException {
        assertKeepsShape("PasswordChanged.v1.json", new PasswordChanged("ada@example.com"));
    }

    @Test
    void transactionCompletedV1KeepsItsShape() throws IOException {
        assertKeepsShape("TransactionCompleted.v1.json", new TransactionCompleted("2".repeat(32)));
    }

    @Test
    void cardAuthorizedV1KeepsItsShape() throws IOException {
        assertKeepsShape("CardAuthorized.v1.json", new CardAuthorized(
                "3".repeat(32), 42L, new BigDecimal("12.50"), CurrencyCode.EUR, "Corner Cafe", "1234"
        ));
    }

    @Test
    void cardAuthorizationReversedV1KeepsItsShape() throws IOException {
        assertKeepsShape("CardAuthorizationReversed.v1.json", new CardAuthorizationReversed(
                "3".repeat(32), 42L, new BigDecimal("12.50"), CurrencyCode.EUR, "Corner Cafe", "1234",
                CardAuthorizationReversalReason.RELEASED
        ));
    }

    @Test
    void statementIssuedV1KeepsItsShape() throws IOException {
        assertKeepsShape("StatementIssued.v1.json", new StatementIssued(
                "5".repeat(32), 42L, new BigDecimal("1000.00"), new BigDecimal("50.00"), LocalDate.of(2026, 3, 8), CurrencyCode.EUR
        ));
    }

    @Test
    void statementPaymentReminderV1KeepsItsShape() throws IOException {
        assertKeepsShape("StatementPaymentReminder.v1.json", new StatementPaymentReminder("5".repeat(32)));
    }

    @Test
    void installmentDueSoonV1KeepsItsShape() throws IOException {
        assertKeepsShape("InstallmentDueSoon.v1.json", new InstallmentDueSoon(
                "4".repeat(32), LocalDate.of(2026, 3, 15)
        ));
    }

    private void assertKeepsShape(String fixture, Object event) throws IOException {
        String json;
        try (InputStream in = getClass().getResourceAsStream("/contracts/" + fixture)) {
            json = new String(in.readAllBytes());
        }

        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(event))).isEqualTo(objectMapper.readTree(json));
        assertThat(objectMapper.readValue(json, event.getClass())).isEqualTo(event);
    }
}
