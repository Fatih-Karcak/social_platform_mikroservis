package com.socialplatform.user_service.repository;

import com.socialplatform.user_service.entity.Follow;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface FollowRepository extends JpaRepository<Follow, Follow.FollowId> {

    long countByIdFolloweeId(UUID followeeId);

    long countByIdFollowerId(UUID followerId);
}
