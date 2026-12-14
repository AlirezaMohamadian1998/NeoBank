package com.neobank.neobank.internalaccount;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// The projection's inbox: one row per internal entry already applied to its Projected balance
@Entity
@Table(name = "projected_internal_entries")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProjectedInternalEntry {

    @Id
    @Column(name = "ledger_entry_id")
    private Long ledgerEntryId;

    @Column(name = "projected_at", nullable = false)
    private Instant projectedAt;
}
