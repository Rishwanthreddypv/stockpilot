
package com.growfin.stockpilot.user;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, Long id);

    long countByRoleAndEnabledTrue(UserRole role);

    // Find an enabled ADMIN to receive low-stock emails.
    Optional<AppUser> findFirstByRoleAndEnabledTrueOrderByIdAsc(
            UserRole role
    );

    @Query(
        value = "select 1 from pg_advisory_xact_lock(20816061)",
        nativeQuery = true
    )
    int lockAccountChanges();
}
