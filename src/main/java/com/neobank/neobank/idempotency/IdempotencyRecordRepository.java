package com.neobank.neobank.idempotency;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {
    Optional<IdempotencyRecord> findByIdempotencyKeyAndCustomer_Email(String idempotencyKey, String customer_email);

    @Query("""
            select r.id from IdempotencyRecord r
            where r.createdAt < :cutoff
            order by r.createdAt, r.id
            """)
    List<Long> findIdsOlderThan(@Param("cutoff") Instant cutoff, Pageable pageable);
}
