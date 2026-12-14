package com.neobank.neobank.notification;

import com.neobank.neobank.mail.MailService;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.transaction.transfer.IncomingTransferReceived;
import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class NotificationConsumer {

    private final ProcessedNotificationEventRepository processedNotificationEventRepository;

    private final MailService mailService;

    private final ObjectMapper objectMapper;

    private final Clock clock;

    // The mail is sent before the inbox row commits: a failed send rolls the row back and is retried,
    // and a crash between the two sends the mail twice, which beats not sending it.
    @KafkaListener(
            id = "notifications",
            topics = "#{T(com.neobank.neobank.outbox.AggregateType).TRANSFER.topic}"
    )
    @Transactional
    public void handle(ConsumerRecord<String, String> record) {
        UUID eventId = UUID.fromString(EventHeaders.read(record, EventHeaders.ID));
        if (processedNotificationEventRepository.insertIfAbsent(eventId, Instant.now(clock)) == 0) {
            return;
        }

        String type = EventHeaders.read(record, EventHeaders.TYPE);
        switch (type) {
            case IncomingTransferReceived.TYPE -> {
                IncomingTransferReceived event = objectMapper.readValue(record.value(), IncomingTransferReceived.class);
                mailService.sendIncomingTransfer(
                        event.recipientEmail(),
                        event.creditedAmount(),
                        event.creditedCurrency(),
                        event.senderFullName(),
                        event.receivingAccountName(),
                        event.receivingAccountLastFour()
                );
            }
            default -> throw new IllegalStateException("No notification for event type " + type);
        }
    }
}
