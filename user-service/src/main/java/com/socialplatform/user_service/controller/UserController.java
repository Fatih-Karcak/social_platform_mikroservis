package com.socialplatform.user_service.controller;

import com.socialplatform.user_service.dto.UpdateProfileRequest;
import com.socialplatform.user_service.dto.UserProfile;
import com.socialplatform.user_service.dto.UserSummary;
import com.socialplatform.user_service.security.AuthenticatedUser;
import com.socialplatform.user_service.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public UserProfile me(@AuthenticationPrincipal AuthenticatedUser user) {
        return userService.getMe(user.id());
    }

    @PatchMapping("/me")
    public UserProfile updateMe(@AuthenticationPrincipal AuthenticatedUser user,
                                @Valid @RequestBody UpdateProfileRequest request) {
        return userService.updateProfile(user.id(), request);
    }

    @GetMapping("/search")
    public List<UserSummary> search(@RequestParam("q") String query) {
        return userService.search(query);
    }

    /** Toplu kimlik çözümleme (ör. sohbet katılımcılarının adları). */
    @GetMapping
    public List<UserSummary> byIds(@RequestParam("ids") Set<UUID> ids) {
        return userService.findByIds(ids);
    }

    @GetMapping("/{username}")
    public UserProfile profile(@PathVariable String username, @AuthenticationPrincipal AuthenticatedUser viewer) {
        return userService.getProfile(username, viewer.id());
    }

    @PutMapping("/{username}/follow")
    public ResponseEntity<Void> follow(@PathVariable String username, @AuthenticationPrincipal AuthenticatedUser user) {
        userService.follow(user.id(), user.username(), username);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{username}/follow")
    public ResponseEntity<Void> unfollow(@PathVariable String username, @AuthenticationPrincipal AuthenticatedUser user) {
        userService.unfollow(user.id(), username);
        return ResponseEntity.noContent().build();
    }
}
