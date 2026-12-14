package com.neobank.neobank.outbox;

import com.neobank.neobank.ledger.InternalEntryPosted;
import com.neobank.neobank.shared.money.CurrencyCode;
import com.neobank.neobank.transaction.EntryDirection;
import com.neobank.neobank.transaction.transfer.IncomingTransferReceived;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;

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

    private void assertKeepsShape(String fixture, Object event) throws IOException {
        String json;
        try (InputStream in = getClass().getResourceAsStream("/contracts/" + fixture)) {
            json = new String(in.readAllBytes());
        }

        assertThat(objectMapper.readTree(objectMapper.writeValueAsString(event))).isEqualTo(objectMapper.readTree(json));
        assertThat(objectMapper.readValue(json, event.getClass())).isEqualTo(event);
    }
}
