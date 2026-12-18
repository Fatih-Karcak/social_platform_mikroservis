package com.socialplatform.common.security;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.security.Principal;

/** Spring Security / STOMP Principal'ından kimliği güvenle çıkarır. */
public final class CurrentUser {

    private CurrentUser() {}

    public static AuthenticatedUser of(Principal principal) {
        if (principal instanceof AuthenticatedUser user) {
            return user;
        }
        if (principal instanceof UsernamePasswordAuthenticationToken token
                && token.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        if (principal instanceof Authentication auth && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        throw new org.springframework.security.authentication.AuthenticationCredentialsNotFoundException(
                "Kimlik doğrulaması gerekli");
    }
}
