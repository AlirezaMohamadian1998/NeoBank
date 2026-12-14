package com.neobank.neobank.outbox;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;

// Joins the caller's transaction, so an event is stored if and only if the change it describes commits
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class OutboxService {

    private final EntityManager entityManager;

    private final ObjectMapper objectMapper;

    private final Clock clock;

    public void record(AggregateType aggregateType, String aggregateId, String type, int eventVersion, Object payload) {
        entityManager.persist(OutboxEvent.createNew(
                aggregateType,
                aggregateId,
                type,
                eventVersion,
                objectMapper.writeValueAsString(payload),
                Instant.now(clock)
        ));
    }
}
