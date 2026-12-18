package com.socialplatform.feed_service.controller;

import com.socialplatform.feed_service.dto.*;
import com.socialplatform.feed_service.security.AuthenticatedUser;
import com.socialplatform.feed_service.service.FeedService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/posts")
public class PostController {

    private final FeedService feedService;

    public PostController(FeedService feedService) {
        this.feedService = feedService;
    }

    @PostMapping
    public ResponseEntity<PostResponse> createPost(@Valid @RequestBody CreatePostRequest request,
                                                   @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(feedService.createPost(user, request));
    }

    /** {@code ?timeline=following} → takip edilenler, varsayılan → keşfet (tüm gönderiler). */
    @GetMapping
    public CursorPage<PostResponse> getFeed(@RequestParam(defaultValue = "ALL") FeedService.Timeline timeline,
                                            @RequestParam(required = false) String cursor,
                                            @RequestParam(defaultValue = "20") int limit,
                                            @AuthenticationPrincipal AuthenticatedUser user) {
        return feedService.getTimeline(timeline, user.id(), cursor, limit);
    }

    @GetMapping("/users/{authorId}")
    public CursorPage<PostResponse> getUserPosts(@PathVariable UUID authorId,
                                                 @RequestParam(required = false) String cursor,
                                                 @RequestParam(defaultValue = "20") int limit,
                                                 @AuthenticationPrincipal AuthenticatedUser user) {
        return feedService.getUserPosts(authorId, user.id(), cursor, limit);
    }

    @GetMapping("/{postId}")
    public PostResponse getPost(@PathVariable UUID postId, @AuthenticationPrincipal AuthenticatedUser user) {
        return feedService.getPost(postId, user.id());
    }

    @DeleteMapping("/{postId}")
    public ResponseEntity<Void> deletePost(@PathVariable UUID postId, @AuthenticationPrincipal AuthenticatedUser user) {
        feedService.deletePost(postId, user.id());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{postId}/like")
    public ResponseEntity<Void> likePost(@PathVariable UUID postId, @AuthenticationPrincipal AuthenticatedUser user) {
        feedService.likePost(postId, user);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{postId}/like")
    public ResponseEntity<Void> unlikePost(@PathVariable UUID postId, @AuthenticationPrincipal AuthenticatedUser user) {
        feedService.unlikePost(postId, user.id());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{postId}/comments")
    public ResponseEntity<CommentResponse> addComment(@PathVariable UUID postId,
                                                      @Valid @RequestBody CreateCommentRequest request,
                                                      @AuthenticationPrincipal AuthenticatedUser user) {
        return ResponseEntity.status(HttpStatus.CREATED).body(feedService.addComment(postId, user, request));
    }

    @GetMapping("/{postId}/comments")
    public CursorPage<CommentResponse> getComments(@PathVariable UUID postId,
                                                   @RequestParam(required = false) String cursor,
                                                   @RequestParam(defaultValue = "20") int limit) {
        return feedService.getComments(postId, cursor, limit);
    }

    @DeleteMapping("/{postId}/comments/{commentId}")
    public ResponseEntity<Void> deleteComment(@PathVariable UUID postId, @PathVariable UUID commentId,
                                              @AuthenticationPrincipal AuthenticatedUser user) {
        feedService.deleteComment(postId, commentId, user.id());
        return ResponseEntity.noContent().build();
    }
}
