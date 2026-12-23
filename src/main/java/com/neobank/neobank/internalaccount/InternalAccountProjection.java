package com.neobank.neobank.internalaccount;

import com.neobank.neobank.ledger.InternalEntryPosted;
import com.neobank.neobank.ledger.LedgerAccount;
import com.neobank.neobank.outbox.EventBatchHandler;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.UnknownEventTypeException;
import com.neobank.neobank.transaction.LedgerEntry;
import com.neobank.neobank.transaction.LedgerEntryRepository;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Component
@RequiredArgsConstructor
public class InternalAccountProjection {

    private final LedgerEntryRepository ledgerEntryRepository;

    private final ProjectedInternalEntryRepository projectedInternalEntryRepository;

    private final EventBatchHandler eventBatchHandler;

    private final ObjectMapper objectMapper;

    private final Clock clock;

    // Events are keyed by the Internal Account, so one account's entries reach a single consumer thread in order
    // and the threads never update the same row.
    @KafkaListener(
            id = "internal-account-projection",
            topics = "#{T(com.neobank.neobank.outbox.AggregateType).INTERNAL_ACCOUNT.topic}",
            concurrency = "3",
            batch = "true"
    )
    public void projectAll(List<ConsumerRecord<String, String>> records) {
        eventBatchHandler.handle(records, this::project);
    }

    @Transactional
    public void project(ConsumerRecord<String, String> record) {
        String type = EventHeaders.readHeader(record, EventHeaders.TYPE);
        if (!InternalEntryPosted.TYPE.equals(type)) {
            throw new UnknownEventTypeException(type);
        }
        EventHeaders.ensureVersion(record, type, InternalEntryPosted.VERSION);

        InternalEntryPosted event = objectMapper.readValue(record.value(), InternalEntryPosted.class);

        LedgerEntry entry = ledgerEntryRepository.findByReference(event.entryReference())
                .orElseThrow(() -> new IllegalStateException("Ledger entry not found: " + event.entryReference()));

        if (projectedInternalEntryRepository.insertIfAbsent(entry.getId(), Instant.now(clock)) == 0) {
            return;
        }

        LedgerAccount ledgerAccount = entry.getLedgerAccount();

        switch (entry.getDirection()) {
            case CREDIT -> ledgerAccount.credit(entry.getAmount());
            case DEBIT -> ledgerAccount.debit(entry.getAmount());
        }
    }
}
