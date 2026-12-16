package com.neobank.neobank.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long>, JpaSpecificationExecutor<AuditEvent> {

    @Query("""
            SELECT e FROM CustomerAuditEvent e
            WHERE e.customer.email = :email
            ORDER BY e.createdAt DESC, e.id DESC
            """)
    Page<CustomerAuditEvent> findCustomerEventsNewestFirst(String email, Pageable pageable);
}
