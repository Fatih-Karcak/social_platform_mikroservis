package com.socialplatform.user_service.service;

import com.socialplatform.user_service.dto.UpdateProfileRequest;
import com.socialplatform.user_service.dto.UserProfile;
import com.socialplatform.user_service.dto.UserSummary;
import com.socialplatform.user_service.entity.Follow;
import com.socialplatform.user_service.entity.User;
import com.socialplatform.user_service.event.UserEvents;
import com.socialplatform.user_service.exception.BadRequestException;
import com.socialplatform.user_service.exception.NotFoundException;
import com.socialplatform.user_service.repository.FollowRepository;
import com.socialplatform.user_service.repository.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Service
public class UserService {

    private static final int MAX_SEARCH_RESULTS = 20;
    private static final int MAX_BATCH = 100;

    private final UserRepository userRepository;
    private final FollowRepository followRepository;
    private final ApplicationEventPublisher events;

    public UserService(UserRepository userRepository, FollowRepository followRepository,
                       ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.followRepository = followRepository;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public UserProfile getProfile(String username, UUID viewerId) {
        User user = userRepository.findByUsernameIgnoreCase(username)
                .filter(User::isActive)
                .orElseThrow(() -> new NotFoundException("Kullanıcı bulunamadı"));
        return toProfile(user, viewerId);
    }

    @Transactional(readOnly = true)
    public UserProfile getMe(UUID userId) {
        return toProfile(findActive(userId), userId);
    }

    @Transactional
    public UserProfile updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = findActive(userId);
        user.setDisplayName(request.displayName().trim());
        user.setBio(request.bio() == null || request.bio().isBlank() ? null : request.bio().trim());
        return toProfile(user, userId);
    }

    @Transactional(readOnly = true)
    public List<UserSummary> search(String query) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty() || q.length() > 50) {
            return List.of();
        }
        return userRepository.searchByPrefix(escapeLike(q), PageRequest.of(0, MAX_SEARCH_RESULTS))
                .stream().map(UserSummary::from).toList();
    }

    @Transactional(readOnly = true)
    public List<UserSummary> findByIds(Collection<UUID> ids) {
        if (ids.size() > MAX_BATCH) {
            throw new BadRequestException("En fazla " + MAX_BATCH + " kullanıcı sorgulanabilir");
        }
        return userRepository.findByIdIn(ids).stream().map(UserSummary::from).toList();
    }

    /** İdempotent: zaten takip ediliyorsa hiçbir şey yapmaz. */
    @Transactional
    public void follow(UUID followerId, String followerUsername, String targetUsername) {
        User target = userRepository.findByUsernameIgnoreCase(targetUsername)
                .filter(User::isActive)
                .orElseThrow(() -> new NotFoundException("Kullanıcı bulunamadı"));
        if (target.getId().equals(followerId)) {
            throw new BadRequestException("Kendinizi takip edemezsiniz");
        }
        var id = new Follow.FollowId(followerId, target.getId());
        if (followRepository.existsById(id)) {
            return;
        }
        followRepository.save(new Follow(followerId, target.getId()));
        events.publishEvent(UserEvents.UserFollowedEvent.of(followerId, followerUsername, target.getId()));
    }

    @Transactional
    public void unfollow(UUID followerId, String targetUsername) {
        User target = userRepository.findByUsernameIgnoreCase(targetUsername)
                .orElseThrow(() -> new NotFoundException("Kullanıcı bulunamadı"));
        var id = new Follow.FollowId(followerId, target.getId());
        if (followRepository.existsById(id)) {
            followRepository.deleteById(id);
            events.publishEvent(UserEvents.UserUnfollowedEvent.of(followerId, target.getId()));
        }
    }

    private User findActive(UUID userId) {
        return userRepository.findById(userId)
                .filter(User::isActive)
                .orElseThrow(() -> new NotFoundException("Kullanıcı bulunamadı"));
    }

    private UserProfile toProfile(User user, UUID viewerId) {
        boolean followedByMe = viewerId != null && !viewerId.equals(user.getId())
                && followRepository.existsById(new Follow.FollowId(viewerId, user.getId()));
        return new UserProfile(user.getId(), user.getUsername(), user.getDisplayName(), user.getBio(),
                user.getCreatedAt(),
                followRepository.countByIdFolloweeId(user.getId()),
                followRepository.countByIdFollowerId(user.getId()),
                followedByMe);
    }

    static String escapeLike(String input) {
        return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
