package com.socialplatform.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Her serviste JWT yeniden doğrulanır (derinlemesine savunma): gateway atlatılsa bile servisler
 * istemcinin gönderdiği kimlik başlıklarına değil, imzalı token'a güvenir.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtVerifier verifier;
    private final Optional<TokenRevocationStore> revocations;

    public JwtAuthenticationFilter(JwtVerifier verifier, Optional<TokenRevocationStore> revocations) {
        this.verifier = verifier;
        this.revocations = revocations;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            verifier.validateBearer(request.getHeader(HttpHeaders.AUTHORIZATION))
                    .filter(user -> revocations.map(r -> !r.isRevoked(user)).orElse(true))
                    .ifPresent(user -> SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(user, null, List.of())));
        }
        chain.doFilter(request, response);
    }
}
