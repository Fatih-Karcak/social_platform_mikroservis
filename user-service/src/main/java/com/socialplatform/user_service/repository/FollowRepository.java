package com.socialplatform.user_service.repository;

import com.socialplatform.user_service.entity.Follow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface FollowRepository extends JpaRepository<Follow, Follow.FollowId> {

    long countByIdFolloweeId(UUID followeeId);

    /** Atomik ve idempotent: eşzamanlı iki takip isteği PK ihlali (500) üretmez; 1 = yeni takip. */
    @Modifying
    @Query(value = """
            INSERT INTO follows (follower_id, followee_id, created_at) VALUES (:follower, :followee, now())
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("follower") UUID follower, @Param("followee") UUID followee);

    /** 1 = gerçekten silindi (yalnızca o zaman unfollow olayı yayınlanır). */
    @Modifying
    @Query(value = "DELETE FROM follows WHERE follower_id = :follower AND followee_id = :followee", nativeQuery = true)
    int deleteIfPresent(@Param("follower") UUID follower, @Param("followee") UUID followee);

    long countByIdFollowerId(UUID followerId);
}
