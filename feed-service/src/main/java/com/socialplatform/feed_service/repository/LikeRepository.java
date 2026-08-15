package com.socialplatform.feed_service.repository;

import com.socialplatform.feed_service.entity.Like;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface LikeRepository extends JpaRepository<Like, UUID> {

    Optional<Like> findByPostIdAndUserId(UUID postId,UUID userId);
    boolean existsByPostIdAndUserId(UUID postId,UUID userId);
    void deleteByPostIdAndUserId(UUID postId,UUID userId);

}
