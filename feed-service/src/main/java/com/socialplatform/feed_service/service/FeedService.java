package com.socialplatform.feed_service.service;
import com.socialplatform.feed_service.dto.*;
import com.socialplatform.feed_service.entity.Comment;
import com.socialplatform.feed_service.entity.Like;
import com.socialplatform.feed_service.entity.Post;
import com.socialplatform.feed_service.event.*;
import com.socialplatform.feed_service.repository.CommentRepository;
import com.socialplatform.feed_service.repository.LikeRepository;
import com.socialplatform.feed_service.repository.PostRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.springframework.util.StringUtils.truncate;

@Service
public class FeedService {

    private final PostRepository postRepository;
    private final LikeRepository likeRepository;
    private final CommentRepository commentRepository;
    private final FeedEventPublisher eventPublisher;

    public FeedService(PostRepository postRepository, LikeRepository likeRepository,
                       CommentRepository commentRepository, FeedEventPublisher eventPublisher) {
        this.postRepository = postRepository;
        this.likeRepository = likeRepository;
        this.commentRepository = commentRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    // Yeni post oluşunca genel feed cache'i geçersiz kılınır — çünkü feed sıralaması değişti
    @CacheEvict(value = "feed",allEntries = true)
    public PostResponse createPost(UUID authorId, String authorUsername, CreatePostRequest request){
        Post post = new Post(authorId,authorUsername, request.content(), request.mediaUrl());
        post=postRepository.save(post);

        eventPublisher.publishPostCreated(
                new PostCreatedEvent(post.getId(), authorId, authorUsername, Instant.now()));

        return toResponse(post, false);
    }
    @Cacheable(value = "feed", key = "#page + '-' + #size")
    public Page<PostResponse> getFeed(int page, int size, UUID currentUserId) {
        Page<Post> posts = postRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(page, size));
        return posts.map(post -> toResponse(post, likeRepository.existsByPostIdAndUserId(post.getId(), currentUserId)));
    }

    @Transactional
    // Beğeni/beğeni geri alma feed'in like_count'unu değiştirdiği için cache'i temizlemek gerekir
    @CacheEvict(value = "feed", allEntries = true)
    public void likePost(UUID postId, UUID userId, String username) {
        if (likeRepository.existsByPostIdAndUserId(postId, userId)) {
            return; // idempotent: zaten beğenilmişse tekrar işlem yapma
        }

        Post post = postRepository.findById(postId)
                .orElseThrow(() -> new NoSuchElementException("Post bulunamadı: " + postId));

        likeRepository.save(new Like(postId, userId));
        post.incrementLikeCount();
        postRepository.save(post);

        eventPublisher.publishPostLiked(
                new PostLikedEvent(postId, post.getAuthorId(), userId, username, Instant.now()));
    }

    @Transactional
    @CacheEvict(value = "feed",allEntries = true)
    public void unlikePost(UUID postId,UUID userId){
        Post post = postRepository.findById(postId).orElseThrow(()->new NoSuchElementException("post bulunamadı"+postId));
        likeRepository.findByPostIdAndUserId(postId,userId).ifPresent(like -> {
            likeRepository.delete(like);
            post.decrementLikeCount();
            postRepository.save(post);
        });

    }


    @Transactional
    @CacheEvict(value = "feed",allEntries = true)
    public CommentResponse addComment(UUID postId,UUID authorId,String authorUsername,CreateCommentRequest request){

        Post post = postRepository.findById(postId).orElseThrow(()->new NoSuchElementException("post bulunamadı"+postId));
        Comment comment = new Comment(postId,authorId,authorUsername, request.content());
        comment=commentRepository.save(comment);
        post.incrementCommentCount();
        postRepository.save(post);
        eventPublisher.publishPostCommented(new PostCommentedEvent(postId,post.getAuthorId(),authorId,authorUsername,truncate(request.content()),Instant.now()));
        return toCommentResponse(comment);
    }
    public Page<CommentResponse> getComments(UUID postId,int page,int size){
        return commentRepository.findByPostIdOrderByCreatedAtDesc(postId,PageRequest.of(page,size)).map(this::toCommentResponse);
    }

    private String truncate(String content){
        return content.length()>100? content.substring(0,100)+"...":content;
    }

    private PostResponse toResponse(Post post, boolean likedByCurrentUser) {
        return new PostResponse(post.getId(), post.getAuthorId(), post.getAuthorUsername(),
                post.getContent(), post.getMediaUrl(), post.getLikeCount(), post.getCommentCount(),
                post.getCreatedAt(), likedByCurrentUser);

    }
    private CommentResponse toCommentResponse(Comment c) {
        return new CommentResponse(c.getId(), c.getPostId(), c.getAuthorId(),
                c.getAuthorUsername(), c.getContent(), c.getCreatedAt());
    }





}
