package com.socialplatform.feed_service.repository;

import com.socialplatform.feed_service.entity.Post;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PostRepository extends JpaRepository<Post, UUID> {

    String KEYSET = "(p.createdAt < :ts OR (p.createdAt = :ts AND p.id < :id))";

    @Query("SELECT p FROM Post p WHERE " + KEYSET + " ORDER BY p.createdAt DESC, p.id DESC")
    List<Post> findPage(@Param("ts") Instant ts, @Param("id") UUID id, Limit limit);

    @Query("SELECT p FROM Post p WHERE p.authorId = :authorId AND " + KEYSET + " ORDER BY p.createdAt DESC, p.id DESC")
    List<Post> findByAuthorPage(@Param("authorId") UUID authorId, @Param("ts") Instant ts, @Param("id") UUID id,
                                Limit limit);

    @Query("""
            SELECT p FROM Post p
            WHERE (p.authorId = :userId OR p.authorId IN
                    (SELECT f.id.followeeId FROM FollowEdge f WHERE f.id.followerId = :userId))
              AND """ + KEYSET + " ORDER BY p.createdAt DESC, p.id DESC")
    List<Post> findFollowingPage(@Param("userId") UUID userId, @Param("ts") Instant ts, @Param("id") UUID id,
                                 Limit limit);

    // Atomik sayaç güncellemeleri: read-modify-write yarışı ve optimistic-lock hataları olmaz
    @Modifying
    @Query("UPDATE Post p SET p.likeCount = p.likeCount + :delta WHERE p.id = :id")
    int adjustLikeCount(@Param("id") UUID id, @Param("delta") long delta);

    @Modifying
    @Query("UPDATE Post p SET p.commentCount = p.commentCount + :delta WHERE p.id = :id")
    int adjustCommentCount(@Param("id") UUID id, @Param("delta") long delta);
}
