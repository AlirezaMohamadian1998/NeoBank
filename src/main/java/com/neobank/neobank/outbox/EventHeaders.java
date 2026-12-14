package com.neobank.neobank.outbox;

import org.apache.kafka.clients.consumer.ConsumerRecord;

import java.nio.charset.StandardCharsets;

// The headers every published event carries, shared by the publisher and the consumers
public final class EventHeaders {

    public static final String ID = "event-id";

    public static final String TYPE = "event-type";

    public static final String VERSION = "event-version";

    private EventHeaders() {
    }

    public static String read(ConsumerRecord<String, String> record, String name) {
        return new String(record.headers().lastHeader(name).value(), StandardCharsets.UTF_8);
    }
}
