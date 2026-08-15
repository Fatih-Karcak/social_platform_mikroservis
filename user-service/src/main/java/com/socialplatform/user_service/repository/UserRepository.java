package com.socialplatform.user_service.repository;

import com.socialplatform.user_service.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

boolean existsByUsername(String username);
boolean existsByEmail(String email);

@Query("SELECT u FROM User u WHERE u.username= :value OR u.email= :value")
    Optional<User> findByUsernameOrEmail(@Param("value") String usernameOrEmail);


}
