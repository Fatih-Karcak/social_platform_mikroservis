package com.socialplatform.user_service.dto;

import org.apache.kafka.common.protocol.types.Field;

import java.util.UUID;

public record AuthResponse(
  String accessToken,
  String refreshToken,
  long expiresIn,
  UUID userId,
  String username

){}

