package com.socialplatform.user_service.dto;

/**
 * Refresh token bilinçli olarak gövdede YOK: yalnızca HttpOnly cookie ile taşınır,
 * böylece XSS durumunda JavaScript tarafından okunamaz.
 */
public record AuthResponse(String accessToken, long expiresIn, UserSummary user) {}
