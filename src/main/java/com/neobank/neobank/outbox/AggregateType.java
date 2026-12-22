package com.neobank.neobank.outbox;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

// Each aggregate type has its own topic, keyed by the aggregate's id, so one aggregate's events stay in order
@Getter
@RequiredArgsConstructor
public enum AggregateType {
    INTERNAL_ACCOUNT("neobank.internal-account", 3),
    TRANSFER("neobank.transfer", 1),
    LOAN("neobank.loan", 1),
    CUSTOMER("neobank.customer", 1),
    APPLICATION("neobank.application", 1),
    TRANSACTION("neobank.transaction", 1),
    CARD_AUTHORIZATION("neobank.card-authorization", 1),
    CREDIT_ACCOUNT("neobank.credit-account", 1);

    private final String topic;

    private final int partitions;

    // Spring Kafka's default name for the topic a failed event is moved to
    public String getDeadLetterTopic() {
        return topic + "-dlt";
    }
}
