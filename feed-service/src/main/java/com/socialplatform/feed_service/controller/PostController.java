package com.socialplatform.feed_service.controller;
import com.socialplatform.feed_service.dto.*;
import com.socialplatform.feed_service.service.FeedService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/posts")
public class PostController {
    private final FeedService feedService;

    public PostController(FeedService feedService){
        this.feedService= feedService;
    }

    @PostMapping
    public ResponseEntity<PostResponse> createPost(@Valid @RequestBody CreatePostRequest request,Authentication auth){
    UUID userId= (UUID) auth.getPrincipal();
    String username= (String) auth.getDetails();
    return ResponseEntity.status(HttpStatus.CREATED).body(feedService.createPost(userId,username,request));

    }
    @GetMapping
    public Page<PostResponse> getFeed(@RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      Authentication auth) {
        UUID userId = (UUID) auth.getPrincipal();
        return feedService.getFeed(page, size, userId);
    }

    @PostMapping("/{postId}/like")
    public ResponseEntity<Void> likePost(@PathVariable UUID postId, Authentication auth) {
        UUID userId = (UUID) auth.getPrincipal();
        String username = (String) auth.getDetails();
        feedService.likePost(postId, userId, username);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{postId}/like")
    public ResponseEntity<Void> unlikePost(@PathVariable UUID postId, Authentication auth) {
        UUID userId = (UUID) auth.getPrincipal();
        feedService.unlikePost(postId, userId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{postId}/comments")
    public ResponseEntity<CommentResponse> addComment(@PathVariable UUID postId,
                                                      @Valid @RequestBody CreateCommentRequest request,
                                                      Authentication auth) {
        UUID userId = (UUID) auth.getPrincipal();
        String username = (String) auth.getDetails();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(feedService.addComment(postId, userId, username, request));
    }

    @GetMapping("/{postId}/comments")
    public Page<CommentResponse> getComments(@PathVariable UUID postId,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return feedService.getComments(postId, page, size);
    }





}
