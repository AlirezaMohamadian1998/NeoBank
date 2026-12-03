package com.neobank.neobank.transaction;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FxInfoRepository extends JpaRepository<FxInfo, Long> {
    boolean existsByLockId(String lockId);
}
