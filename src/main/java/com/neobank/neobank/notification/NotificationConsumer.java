package com.neobank.neobank.notification;

import com.neobank.neobank.application.ApplicationApproved;
import com.neobank.neobank.application.ApplicationDeclined;
import com.neobank.neobank.loan.InstallmentDueSoon;
import com.neobank.neobank.loan.collection.CollectionFailed;
import com.neobank.neobank.customer.CustomerService;
import com.neobank.neobank.customer.PasswordChanged;
import com.neobank.neobank.customer.PasswordResetRequested;
import com.neobank.neobank.customer.SignupRequested;
import com.neobank.neobank.mail.MailService;
import com.neobank.neobank.outbox.EventHeaders;
import com.neobank.neobank.outbox.UnknownEventTypeException;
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

    private final CustomerService customerService;

    private final ObjectMapper objectMapper;

    private final Clock clock;

    // The mail is sent before the inbox row commits: a failed send rolls the row back and is retried,
    // and a crash between the two sends the mail twice, which beats not sending it.
    @KafkaListener(
            id = "notifications",
            topics = {
                    "#{T(com.neobank.neobank.outbox.AggregateType).TRANSFER.topic}",
                    "#{T(com.neobank.neobank.outbox.AggregateType).LOAN.topic}",
                    "#{T(com.neobank.neobank.outbox.AggregateType).CUSTOMER.topic}",
                    "#{T(com.neobank.neobank.outbox.AggregateType).APPLICATION.topic}"
            }
    )
    @Transactional
    public void handle(ConsumerRecord<String, String> record) {
        UUID eventId = UUID.fromString(EventHeaders.readHeader(record, EventHeaders.ID));
        if (processedNotificationEventRepository.insertIfAbsent(eventId, Instant.now(clock)) == 0) {
            return;
        }

        String type = EventHeaders.readHeader(record, EventHeaders.TYPE);
        switch (type) {
            case IncomingTransferReceived.TYPE -> {
                EventHeaders.ensureVersion(record, type, IncomingTransferReceived.VERSION);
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
            case CollectionFailed.TYPE -> {
                EventHeaders.ensureVersion(record, type, CollectionFailed.VERSION);
                CollectionFailed event = objectMapper.readValue(record.value(), CollectionFailed.class);
                mailService.sendCollectionFailed(
                        event.recipientEmail(),
                        event.dueDate(),
                        event.reason(),
                        event.amountNeeded(),
                        event.currency(),
                        event.repaymentAccountName(),
                        event.repaymentAccountLastFour()
                );
            }
            // Inbox-only event; no email for it
            case InstallmentDueSoon.TYPE -> {}
            case SignupRequested.TYPE -> {
                EventHeaders.ensureVersion(record, type, SignupRequested.VERSION);
                customerService.sendSignupMail(objectMapper.readValue(record.value(), SignupRequested.class).email());
            }
            case PasswordResetRequested.TYPE -> {
                EventHeaders.ensureVersion(record, type, PasswordResetRequested.VERSION);
                customerService.sendPasswordResetMail(objectMapper.readValue(record.value(), PasswordResetRequested.class).email());
            }
            case PasswordChanged.TYPE -> {
                EventHeaders.ensureVersion(record, type, PasswordChanged.VERSION);
                mailService.sendPasswordChanged(objectMapper.readValue(record.value(), PasswordChanged.class).email());
            }
            case ApplicationApproved.TYPE -> {
                EventHeaders.ensureVersion(record, type, ApplicationApproved.VERSION);
                ApplicationApproved event = objectMapper.readValue(record.value(), ApplicationApproved.class);
                mailService.sendApplicationApproved(event.recipientEmail(), event.kind(), event.amount(), event.currency());
            }
            case ApplicationDeclined.TYPE -> {
                EventHeaders.ensureVersion(record, type, ApplicationDeclined.VERSION);
                ApplicationDeclined event = objectMapper.readValue(record.value(), ApplicationDeclined.class);
                mailService.sendApplicationDeclined(event.recipientEmail(), event.kind(), event.reason());
            }
            default -> throw new UnknownEventTypeException(type);
        }
    }
}
