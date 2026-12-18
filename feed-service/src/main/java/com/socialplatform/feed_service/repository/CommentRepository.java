package com.socialplatform.feed_service.repository;

import com.socialplatform.feed_service.entity.Comment;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CommentRepository extends JpaRepository<Comment, UUID> {

    @Query("""
            SELECT c FROM Comment c WHERE c.postId = :postId
              AND (c.createdAt < :ts OR (c.createdAt = :ts AND c.id < :id))
            ORDER BY c.createdAt DESC, c.id DESC""")
    List<Comment> findPage(@Param("postId") UUID postId, @Param("ts") Instant ts, @Param("id") UUID id, Limit limit);
}
