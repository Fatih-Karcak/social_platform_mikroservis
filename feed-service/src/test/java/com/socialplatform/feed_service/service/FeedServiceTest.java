package com.socialplatform.feed_service.service;

import com.socialplatform.feed_service.dto.CreatePostRequest;
import com.socialplatform.feed_service.dto.CursorPage;
import com.socialplatform.feed_service.dto.PostResponse;
import com.socialplatform.feed_service.entity.Post;
import com.socialplatform.feed_service.event.FeedEvents;
import com.socialplatform.feed_service.exception.ForbiddenException;
import com.socialplatform.feed_service.exception.NotFoundException;
import com.socialplatform.feed_service.repository.CommentRepository;
import com.socialplatform.feed_service.repository.LikeRepository;
import com.socialplatform.feed_service.repository.PostRepository;
import com.socialplatform.feed_service.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FeedServiceTest {

    private final PostRepository posts = mock(PostRepository.class);
    private final LikeRepository likes = mock(LikeRepository.class);
    private final CommentRepository comments = mock(CommentRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final FeedService service = new FeedService(posts, likes, comments, events);
    private final AuthenticatedUser alice = new AuthenticatedUser(UUID.randomUUID(), "alice");
    private final AuthenticatedUser bob = new AuthenticatedUser(UUID.randomUUID(), "bob");

    private Post post(UUID authorId, Instant createdAt) {
        Post p = new Post(authorId, "author", "hello", null);
        ReflectionTestUtils.setField(p, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(p, "createdAt", createdAt);
        return p;
    }

    @Test
    void likeIsIdempotentAndOnlyFirstLikePublishesEvent() {
        Post p = post(bob.id(), Instant.now());
        when(posts.findById(p.getId())).thenReturn(Optional.of(p));
        when(likes.insertIgnore(p.getId(), alice.id())).thenReturn(1).thenReturn(0);

        service.likePost(p.getId(), alice);
        service.likePost(p.getId(), alice);

        verify(posts, times(1)).adjustLikeCount(p.getId(), 1);
        verify(events, times(1)).publishEvent(any(FeedEvents.PostLikedEvent.class));
    }

    @Test
    void unlikeWithoutExistingLikeDoesNotDecrement() {
        Post p = post(bob.id(), Instant.now());
        when(posts.findById(p.getId())).thenReturn(Optional.of(p));
        when(likes.deleteLike(p.getId(), alice.id())).thenReturn(0);

        service.unlikePost(p.getId(), alice.id());

        verify(posts, never()).adjustLikeCount(any(), anyLong());
    }

    @Test
    void likingMissingPostIs404() {
        UUID id = UUID.randomUUID();
        when(posts.findById(id)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.likePost(id, alice)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void onlyAuthorCanDeletePost() {
        Post p = post(bob.id(), Instant.now());
        when(posts.findById(p.getId())).thenReturn(Optional.of(p));
        assertThatThrownBy(() -> service.deletePost(p.getId(), alice.id())).isInstanceOf(ForbiddenException.class);
        verify(posts, never()).delete(any());
    }

    @Test
    void timelineComputesLikedFlagsPerViewerWithSingleQueryAndReturnsCursor() {
        Instant now = Instant.now();
        List<Post> rows = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            rows.add(post(bob.id(), now.minusSeconds(i)));
        }
        when(posts.findPage(any(), any(), eq(Limit.of(3)))).thenReturn(rows);
        when(likes.findLikedPostIds(eq(alice.id()), anyCollection())).thenReturn(List.of(rows.get(0).getId()));

        CursorPage<PostResponse> page = service.getTimeline(FeedService.Timeline.ALL, alice.id(), null, 2);

        assertThat(page.items()).hasSize(2);
        assertThat(page.items().get(0).likedByCurrentUser()).isTrue();
        assertThat(page.items().get(1).likedByCurrentUser()).isFalse();
        assertThat(page.nextCursor()).isNotNull();
        verify(likes, times(1)).findLikedPostIds(eq(alice.id()), anyCollection());
    }

    @Test
    void pageSizeIsClamped() {
        when(posts.findPage(any(), any(), any())).thenReturn(List.of());
        service.getTimeline(FeedService.Timeline.ALL, alice.id(), null, 1_000_000);
        verify(posts).findPage(any(), any(), eq(Limit.of(FeedService.MAX_PAGE_SIZE + 1)));
    }

    @Test
    void createPostStripsContentAndPublishesEvent() {
        when(posts.save(any(Post.class))).thenAnswer(i -> {
            Post p = i.getArgument(0);
            ReflectionTestUtils.setField(p, "id", UUID.randomUUID());
            return p;
        });
        PostResponse r = service.createPost(alice, new CreatePostRequest("  merhaba  ", null));
        assertThat(r.content()).isEqualTo("merhaba");
        verify(events).publishEvent(any(FeedEvents.PostCreatedEvent.class));
    }
}
