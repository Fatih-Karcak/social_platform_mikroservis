package com.socialplatform.messaging_service.dto;

import jakarta.validation.constraints.NotBlank;

public record SendMessageRequest (
    @NotBlank String conversationId,     // SOHBETİN KİMLİĞİ
    @NotBlank String content   // SOHBETİN İÇERİĞİ
){}

