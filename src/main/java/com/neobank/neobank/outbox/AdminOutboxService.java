package com.neobank.neobank.outbox;

import com.neobank.neobank.outbox.dto.OutboxStatusResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AdminOutboxService {

    private final OutboxEventRepository outboxEventRepository;

    public OutboxStatusResponse getOutboxStatus() {
        return new OutboxStatusResponse(
                outboxEventRepository.countByPublishedAtIsNull(),
                outboxEventRepository.findFirstByPublishedAtIsNullOrderByPosition().map(OutboxEvent::getCreatedAt).orElse(null)
        );
    }
}
