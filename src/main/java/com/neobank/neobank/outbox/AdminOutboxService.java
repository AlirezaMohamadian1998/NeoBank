package com.neobank.neobank.outbox;

import com.neobank.neobank.outbox.dto.DeadLetterTopicResponse;
import com.neobank.neobank.outbox.dto.DeadLettersResponse;
import com.neobank.neobank.outbox.dto.OutboxStatusResponse;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ListOffsetsOptions;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
public class AdminOutboxService {

    private static final int TIMEOUT_MILLIS = 5000;

    private final OutboxEventRepository outboxEventRepository;

    private final Admin kafkaAdminClient;

    public AdminOutboxService(OutboxEventRepository outboxEventRepository, @Lazy Admin kafkaAdminClient) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaAdminClient = kafkaAdminClient;
    }

    public OutboxStatusResponse getOutboxStatus() {
        return new OutboxStatusResponse(
                outboxEventRepository.countByPublishedAtIsNull(),
                outboxEventRepository.findFirstByPublishedAtIsNullOrderByPosition().map(OutboxEvent::getCreatedAt).orElse(null)
        );
    }

    public DeadLettersResponse getDeadLetters() {
        Map<TopicPartition, Long> firstOffsets = deadLetterOffsets(OffsetSpec.earliest());
        Map<TopicPartition, Long> endOffsets = deadLetterOffsets(OffsetSpec.latest());

        List<DeadLetterTopicResponse> topics = Arrays.stream(AggregateType.values())
                .map(type -> new DeadLetterTopicResponse(
                        type.getTopic(),
                        deadLetterPartitions(type).stream()
                                .mapToLong(partition -> endOffsets.get(partition) - firstOffsets.get(partition))
                                .sum()
                ))
                .toList();

        return new DeadLettersResponse(topics.stream().mapToLong(DeadLetterTopicResponse::waiting).sum(), topics);
    }

    private Map<TopicPartition, Long> deadLetterOffsets(OffsetSpec offsetSpec) {
        Map<TopicPartition, OffsetSpec> request = Arrays.stream(AggregateType.values())
                .flatMap(type -> deadLetterPartitions(type).stream())
                .collect(Collectors.toMap(Function.identity(), partition -> offsetSpec));

        try {
            return kafkaAdminClient.listOffsets(request, new ListOffsetsOptions().timeoutMs(TIMEOUT_MILLIS)).all().get()
                    .entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().offset()));
        } catch (ExecutionException e) {
            throw new KafkaUnavailableException("Kafka didn't answer, so its Dead Letters can't be read", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaUnavailableException("Reading the Dead Letters was interrupted", e);
        }
    }

    private static List<TopicPartition> deadLetterPartitions(AggregateType type) {
        return IntStream.range(0, type.getPartitions())
                .mapToObj(partition -> new TopicPartition(type.getDeadLetterTopic(), partition))
                .toList();
    }
}
