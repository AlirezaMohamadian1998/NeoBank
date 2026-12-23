package com.neobank.neobank.internalaccount;

import jakarta.persistence.QueryHint;
import org.hibernate.jpa.HibernateHints;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface ProjectedInternalEntryRepository extends JpaRepository<ProjectedInternalEntry, Long> {

    // 0 when the entry was already projected, so a redelivered event is skipped without an exception
    // Leaves the balance change to the end of the transaction, like the lookup before it
    @Modifying
    @QueryHints(@QueryHint(name = HibernateHints.HINT_FLUSH_MODE, value = "COMMIT"))
    @Query(value = """
            INSERT INTO projected_internal_entries (ledger_entry_id, projected_at)
            VALUES (:ledgerEntryId, :projectedAt)
            ON CONFLICT (ledger_entry_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("ledgerEntryId") Long ledgerEntryId, @Param("projectedAt") Instant projectedAt);
}
