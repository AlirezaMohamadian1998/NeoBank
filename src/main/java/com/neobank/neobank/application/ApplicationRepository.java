package com.neobank.neobank.application;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ApplicationRepository extends JpaRepository<Application, Long> {

    // The only query form of Application.getStatus(now): EXPIRED is never stored, so it's PENDING past expiresAt.
    // Use with the alias "application" and a :now parameter.
    String IS_PENDING = "(application.status = com.neobank.neobank.application.ApplicationStatus.PENDING"
            + " AND application.expiresAt > :now)";

    String IS_EXPIRED = "(application.status = com.neobank.neobank.application.ApplicationStatus.PENDING"
            + " AND application.expiresAt <= :now)";
}
