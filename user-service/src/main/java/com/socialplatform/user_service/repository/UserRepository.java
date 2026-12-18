package com.socialplatform.user_service.repository;

import com.socialplatform.user_service.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    Optional<User> findByUsernameIgnoreCase(String username);

    @Query("SELECT u FROM User u WHERE lower(u.username) = lower(:value) OR lower(u.email) = lower(:value)")
    Optional<User> findByUsernameOrEmail(@Param("value") String usernameOrEmail);

    /** Prefix araması; {@code prefix} içindeki LIKE joker karakterleri çağıran tarafından escape edilmelidir. */
    @Query("""
            SELECT u FROM User u
            WHERE u.status = com.socialplatform.user_service.entity.User.UserStatus.ACTIVE
              AND (lower(u.username) LIKE concat(lower(:prefix), '%') ESCAPE '\\'
                   OR lower(u.displayName) LIKE concat(lower(:prefix), '%') ESCAPE '\\')
            ORDER BY u.username
            """)
    List<User> searchByPrefix(@Param("prefix") String prefix, Pageable pageable);

    List<User> findByIdIn(Collection<UUID> ids);
}
