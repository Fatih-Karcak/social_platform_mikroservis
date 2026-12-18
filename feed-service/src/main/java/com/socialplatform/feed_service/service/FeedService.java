package com.socialplatform.feed_service.service;

import com.socialplatform.feed_service.dto.*;
import com.socialplatform.feed_service.entity.Comment;
import com.socialplatform.feed_service.entity.Post;
import com.socialplatform.feed_service.event.FeedEvents;
import com.socialplatform.feed_service.exception.ForbiddenException;
import com.socialplatform.feed_service.exception.NotFoundException;
import com.socialplatform.feed_service.repository.CommentRepository;
import com.socialplatform.feed_service.repository.LikeRepository;
import com.socialplatform.feed_service.repository.PostRepository;
import com.socialplatform.feed_service.security.AuthenticatedUser;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

@Service
public class FeedService {

    public static final int MAX_PAGE_SIZE = 50;

    public enum Timeline { ALL, FOLLOWING }

    private final PostRepository postRepository;
    private final LikeRepository likeRepository;
    private final CommentRepository commentRepository;
    private final ApplicationEventPublisher events;

    public FeedService(PostRepository postRepository, LikeRepository likeRepository,
                       CommentRepository commentRepository, ApplicationEventPublisher events) {
        this.postRepository = postRepository;
        this.likeRepository = likeRepository;
        this.commentRepository = commentRepository;
        this.events = events;
    }

    @Transactional
    public PostResponse createPost(AuthenticatedUser author, CreatePostRequest request) {
        Post post = postRepository.save(
                new Post(author.id(), author.username(), request.content().strip(), request.mediaId()));
        events.publishEvent(new FeedEvents.PostCreatedEvent(
                UUID.randomUUID(), post.getId(), author.id(), author.username(), Instant.now()));
        return toResponse(post, false);
    }

    @Transactional(readOnly = true)
    public CursorPage<PostResponse> getTimeline(Timeline timeline, UUID viewerId, String cursor, int limit) {
        Cursor c = Cursor.decode(cursor);
        int size = clamp(limit);
        List<Post> posts = switch (timeline) {
            case ALL -> postRepository.findPage(c.createdAt(), c.id(), Limit.of(size + 1));
            case FOLLOWING -> postRepository.findFollowingPage(viewerId, c.createdAt(), c.id(), Limit.of(size + 1));
        };
        return toPage(posts, size, viewerId);
    }

    @Transactional(readOnly = true)
    public CursorPage<PostResponse> getUserPosts(UUID authorId, UUID viewerId, String cursor, int limit) {
        Cursor c = Cursor.decode(cursor);
        int size = clamp(limit);
        return toPage(postRepository.findByAuthorPage(authorId, c.createdAt(), c.id(), Limit.of(size + 1)),
                size, viewerId);
    }

    @Transactional(readOnly = true)
    public PostResponse getPost(UUID postId, UUID viewerId) {
        Post post = findPost(postId);
        return toResponse(post, !likeRepository.findLikedPostIds(viewerId, List.of(postId)).isEmpty());
    }

    @Transactional
    public void deletePost(UUID postId, UUID requesterId) {
        Post post = findPost(postId);
        if (!post.getAuthorId().equals(requesterId)) {
            throw new ForbiddenException("Yalnızca kendi gönderinizi silebilirsiniz");
        }
        postRepository.delete(post); // beğeni/yorumlar ON DELETE CASCADE ile silinir
    }

    /** İdempotent: aynı kullanıcı aynı gönderiyi iki kez beğenirse sayaç artmaz ve event yayınlanmaz. */
    @Transactional
    public void likePost(UUID postId, AuthenticatedUser user) {
        Post post = findPost(postId);
        if (likeRepository.insertIgnore(postId, user.id()) == 1) {
            postRepository.adjustLikeCount(postId, 1);
            events.publishEvent(new FeedEvents.PostLikedEvent(UUID.randomUUID(), postId, post.getAuthorId(),
                    user.id(), user.username(), Instant.now()));
        }
    }

    @Transactional
    public void unlikePost(UUID postId, UUID userId) {
        findPost(postId);
        if (likeRepository.deleteLike(postId, userId) == 1) {
            postRepository.adjustLikeCount(postId, -1);
        }
    }

    @Transactional
    public CommentResponse addComment(UUID postId, AuthenticatedUser author, CreateCommentRequest request) {
        Post post = findPost(postId);
        String content = request.content().strip();
        Comment comment = commentRepository.save(new Comment(postId, author.id(), author.username(), content));
        postRepository.adjustCommentCount(postId, 1);
        events.publishEvent(new FeedEvents.PostCommentedEvent(UUID.randomUUID(), postId, comment.getId(),
                post.getAuthorId(), author.id(), author.username(), preview(content), Instant.now()));
        return toCommentResponse(comment);
    }

    @Transactional
    public void deleteComment(UUID postId, UUID commentId, UUID requesterId) {
        Post post = findPost(postId);
        Comment comment = commentRepository.findById(commentId)
                .filter(c -> c.getPostId().equals(postId))
                .orElseThrow(() -> new NotFoundException("Yorum bulunamadı"));
        // Yorumu yazan veya gönderinin sahibi silebilir (moderasyon)
        if (!comment.getAuthorId().equals(requesterId) && !post.getAuthorId().equals(requesterId)) {
            throw new ForbiddenException("Bu yorumu silme yetkiniz yok");
        }
        commentRepository.delete(comment);
        postRepository.adjustCommentCount(postId, -1);
    }

    @Transactional(readOnly = true)
    public CursorPage<CommentResponse> getComments(UUID postId, String cursor, int limit) {
        findPost(postId);
        Cursor c = Cursor.decode(cursor);
        int size = clamp(limit);
        List<Comment> comments = commentRepository.findPage(postId, c.createdAt(), c.id(), Limit.of(size + 1));
        return slice(comments, size, this::toCommentResponse, cm -> new Cursor(cm.getCreatedAt(), cm.getId()));
    }

    private CursorPage<PostResponse> toPage(List<Post> posts, int size, UUID viewerId) {
        List<Post> visible = posts.size() > size ? posts.subList(0, size) : posts;
        Set<UUID> liked = visible.isEmpty() ? Set.of()
                : new HashSet<>(likeRepository.findLikedPostIds(viewerId, visible.stream().map(Post::getId).toList()));
        return slice(posts, size, p -> toResponse(p, liked.contains(p.getId())),
                p -> new Cursor(p.getCreatedAt(), p.getId()));
    }

    /** Bir fazla kayıt çekilir: varsa sonraki sayfa mevcuttur (ayrı COUNT sorgusu gerekmez). */
    private static <E, R> CursorPage<R> slice(List<E> rows, int size, Function<E, R> mapper,
                                               Function<E, Cursor> cursorOf) {
        boolean hasMore = rows.size() > size;
        List<E> page = hasMore ? rows.subList(0, size) : rows;
        String next = hasMore ? cursorOf.apply(page.getLast()).encode() : null;
        return new CursorPage<>(page.stream().map(mapper).toList(), next);
    }

    private Post findPost(UUID postId) {
        return postRepository.findById(postId).orElseThrow(() -> new NotFoundException("Gönderi bulunamadı"));
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_PAGE_SIZE));
    }

    static String preview(String content) {
        return content.length() > 100 ? content.substring(0, 100) + "…" : content;
    }

    private static PostResponse toResponse(Post p, boolean liked) {
        return new PostResponse(p.getId(), p.getAuthorId(), p.getAuthorUsername(), p.getContent(), p.getMediaId(),
                p.getLikeCount(), p.getCommentCount(), p.getCreatedAt(), liked);
    }

    private CommentResponse toCommentResponse(Comment c) {
        return new CommentResponse(c.getId(), c.getPostId(), c.getAuthorId(), c.getAuthorUsername(),
                c.getContent(), c.getCreatedAt());
    }
}
