package com.socialplatform.api_gateway.filter;

import com.socialplatform.api_gateway.security.JwtService;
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

    private static final String SECRET = "test-secret-test-secret-test-secret-1234";
    private final JwtAuthenticationGlobalFilter filter = new JwtAuthenticationGlobalFilter(new JwtService(SECRET));

    private static String token(UUID id) {
        return Jwts.builder().issuer("social-platform").subject(id.toString())
                .claim("username", "ali").claim("type", "access")
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8))).compact();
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
