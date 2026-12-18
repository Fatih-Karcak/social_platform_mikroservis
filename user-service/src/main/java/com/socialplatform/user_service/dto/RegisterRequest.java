package com.socialplatform.user_service.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Size(min = 3, max = 30)
        @Pattern(regexp = "^[a-zA-Z0-9_]+$", message = "Kullanıcı adı yalnızca harf, rakam ve _ içerebilir")
        String username,

        @NotBlank @Email @Size(max = 254)
        String email,

        // bcrypt 72 byte'tan sonrasını yok sayar; çok baytlı karakterler için 64 karakter güvenli üst sınır
        @NotBlank @Size(min = 8, max = 64)
        @Pattern(regexp = "^(?=.*[A-Z])(?=.*[a-z])(?=.*\\d).+$",
                message = "Şifre en az bir büyük harf, bir küçük harf ve bir rakam içermeli")
        String password,

        @Size(max = 50)
        String displayName
) {}
