package com.socialplatform.user_service.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(

    @NotBlank
    String usernameOrEmail,
    @NotBlank String password

            ){}
