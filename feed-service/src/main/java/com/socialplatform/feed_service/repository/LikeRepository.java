package com.socialplatform.feed_service.repository;

import com.socialplatform.feed_service.entity.Like;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Beğeniler native SQL ile yönetilir: INSERT ... ON CONFLICT DO NOTHING eşzamanlı çift tıklamada
 * unique-constraint hatası (500) yerine sessizce idempotent davranır.
 */
@Repository
public interface LikeRepository extends JpaRepository<Like, UUID> {

    @Modifying
    @Query(value = "INSERT INTO likes (post_id, user_id) VALUES (:postId, :userId) ON CONFLICT (post_id, user_id) DO NOTHING",
            nativeQuery = true)
    int insertIgnore(@Param("postId") UUID postId, @Param("userId") UUID userId);

    @Modifying
    @Query(value = "DELETE FROM likes WHERE post_id = :postId AND user_id = :userId", nativeQuery = true)
    int deleteLike(@Param("postId") UUID postId, @Param("userId") UUID userId);

    /** N+1 yerine tek sorgu: sayfadaki gönderilerden hangilerini kullanıcı beğenmiş. */
    @Query(value = "SELECT post_id FROM likes WHERE user_id = :userId AND post_id IN (:postIds)", nativeQuery = true)
    List<UUID> findLikedPostIds(@Param("userId") UUID userId, @Param("postIds") Collection<UUID> postIds);
}
