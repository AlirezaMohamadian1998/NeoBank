package com.neobank.neobank.admin;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface AdminRepository extends JpaRepository<Admin, Long> {

    Optional<Admin> findByEmail(String email);

    // ON CONFLICT, so instances starting together can't fail each other on the unique email
    @Modifying
    @Query(value = """
            INSERT INTO admins (email, created_at, updated_at)
            VALUES (:email, :now, :now)
            ON CONFLICT (email) DO NOTHING
            """, nativeQuery = true)
    void insertIfMissing(@Param("email") String email, @Param("now") Instant now);
}
