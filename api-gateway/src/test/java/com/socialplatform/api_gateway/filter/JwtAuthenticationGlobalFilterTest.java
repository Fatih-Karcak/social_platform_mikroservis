package com.socialplatform.api_gateway.filter;

import com.socialplatform.api_gateway.security.ReactiveTokenRevocationChecker;
import com.socialplatform.common.security.JwtIssuer;
import com.socialplatform.common.security.JwtVerifier;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class JwtAuthenticationGlobalFilterTest {

    private static final java.security.KeyPair KEYS = keyPair();
    private static final JwtIssuer ISSUER = new JwtIssuer(KEYS.getPrivate(), KEYS.getPublic(), 900,
            java.time.Clock.systemUTC());
    private final ReactiveTokenRevocationChecker revocations = org.mockito.Mockito.mock(ReactiveTokenRevocationChecker.class);
    private final JwtAuthenticationGlobalFilter filter = new JwtAuthenticationGlobalFilter(
            new JwtVerifier(java.util.Base64.getEncoder().encodeToString(KEYS.getPublic().getEncoded())), revocations);

    {
        org.mockito.Mockito.when(revocations.isRevoked(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.just(false));
    }

    private static java.security.KeyPair keyPair() {
        try {
            var gen = java.security.KeyPairGenerator.getInstance("EC");
            gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
            return gen.generateKeyPair();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String token(UUID id) {
        return ISSUER.issue(id, "ali");
    }

    /** Güvenlik regresyonu: eski paylaşılan HS256 sırrıyla imzalanmış token artık kabul edilmez. */
    @Test
    void rejectsLegacyHs256Tokens() {
        String legacy = Jwts.builder().issuer("social-platform").subject(UUID.randomUUID().toString())
                .claim("username", "ali").claim("type", "access").issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor("dev-only-secret-change-me-please-0123456789abcdef"
                        .getBytes(StandardCharsets.UTF_8))).compact();
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/posts")
                .header("Authorization", "Bearer " + legacy));
        var chain = new CapturingChain();
        filter.filter(exchange, chain).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(chain.captured.get()).isNull();
    }

    /** "Tüm cihazlardan çık" sonrası geçerli imzalı token da reddedilir. */
    @Test
    void rejectsRevokedToken() {
        org.mockito.Mockito.when(revocations.isRevoked(org.mockito.ArgumentMatchers.any())).thenReturn(Mono.just(true));
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/posts")
                .header("Authorization", "Bearer " + token(UUID.randomUUID())));
        var chain = new CapturingChain();
        filter.filter(exchange, chain).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(chain.captured.get()).isNull();
    }

    private static final class CapturingChain implements GatewayFilterChain {
        final AtomicReference<ServerWebExchange> captured = new AtomicReference<>();
        @Override
        public Mono<Void> filter(ServerWebExchange exchange) {
            captured.set(exchange);
            return Mono.empty();
        }
    }

    @Test
    void rejectsProtectedPathWithoutToken() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/posts"));
        var chain = new CapturingChain();
        filter.filter(exchange, chain).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(chain.captured.get()).isNull();
    }

    @Test
    void stripsSpoofedIdentityHeadersOnOpenPaths() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/auth/login")
                .header("X-User-Id", UUID.randomUUID().toString()));
        var chain = new CapturingChain();
        filter.filter(exchange, chain).block();
        assertThat(chain.captured.get().getRequest().getHeaders().containsHeader("X-User-Id")).isFalse();
    }

    @Test
    void openPathRequiresMatchingMethod() {
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.delete("/api/v1/auth/login"));
        filter.filter(exchange, new CapturingChain()).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void forwardsVerifiedIdentityAndOverridesSpoofedHeader() {
        UUID id = UUID.randomUUID();
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/posts")
                .header("Authorization", "Bearer " + token(id))
                .header("X-User-Id", UUID.randomUUID().toString()));
        var chain = new CapturingChain();
        filter.filter(exchange, chain).block();
        assertThat(chain.captured.get().getRequest().getHeaders().get("X-User-Id")).containsExactly(id.toString());
    }

    @Test
    void mediaFileIsPublicButMediaUploadIsNot() {
        var file = MockServerWebExchange.from(MockServerHttpRequest.get("/api/v1/media/" + UUID.randomUUID() + "/file"));
        var chain = new CapturingChain();
        filter.filter(file, chain).block();
        assertThat(chain.captured.get()).isNotNull();

        var upload = MockServerWebExchange.from(MockServerHttpRequest.post("/api/v1/media"));
        filter.filter(upload, new CapturingChain()).block();
        assertThat(upload.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
