package com.socialplatform.feed_service.repository;

import com.socialplatform.feed_service.entity.FollowEdge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface FollowEdgeRepository extends JpaRepository<FollowEdge, FollowEdge.Key> {

    @Modifying
    @Query(value = "INSERT INTO follow_edges (follower_id, followee_id) VALUES (:follower, :followee) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int insertIgnore(@Param("follower") UUID follower, @Param("followee") UUID followee);

    @Modifying
    @Query(value = "DELETE FROM follow_edges WHERE follower_id = :follower AND followee_id = :followee", nativeQuery = true)
    int deleteEdge(@Param("follower") UUID follower, @Param("followee") UUID followee);
}
