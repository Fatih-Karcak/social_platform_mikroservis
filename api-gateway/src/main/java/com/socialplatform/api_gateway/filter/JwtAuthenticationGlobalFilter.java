package com.socialplatform.api_gateway.filter;

import com.socialplatform.api_gateway.security.ReactiveTokenRevocationChecker;
import com.socialplatform.common.security.JwtVerifier;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Gateway'in ilk savunma hattı:
 * <ol>
 *   <li>İstemcinin gönderdiği kimlik header'larını (X-User-Id, X-Username) her zaman siler → header spoofing engellenir</li>
 *   <li>Açık uçlar dışında geçerli bir access token zorunludur</li>
 *   <li>Her isteğe korelasyon için X-Request-Id ekler</li>
 * </ol>
 * Servisler ayrıca JWT'yi kendileri de doğrular (defense in depth).
 */
@Component
public class JwtAuthenticationGlobalFilter implements GlobalFilter, Ordered {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USERNAME_HEADER = "X-Username";
    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    private record OpenEndpoint(HttpMethod method, String pattern) {}

    private static final List<OpenEndpoint> OPEN_ENDPOINTS = List.of(
            new OpenEndpoint(HttpMethod.POST, "/api/v1/auth/register"),
            new OpenEndpoint(HttpMethod.POST, "/api/v1/auth/login"),
            new OpenEndpoint(HttpMethod.POST, "/api/v1/auth/refresh"),
            new OpenEndpoint(HttpMethod.POST, "/api/v1/auth/logout"),
            // Medya içeriği tahmin edilemez UUID ile herkese açık sunulur (<img> etiketi header gönderemez)
            new OpenEndpoint(HttpMethod.GET, "/api/v1/media/*/file"),
            new OpenEndpoint(HttpMethod.GET, "/api/v1/media/*/thumbnail"),
            // WebSocket handshake'i açık; kimlik doğrulama STOMP CONNECT frame'inde yapılır
            new OpenEndpoint(HttpMethod.GET, "/ws/**"),
            new OpenEndpoint(HttpMethod.GET, "/actuator/health/**"),
            new OpenEndpoint(HttpMethod.GET, "/actuator/health")
    );

    private final AntPathMatcher matcher = new AntPathMatcher();
    private final JwtVerifier verifier;
    private final ReactiveTokenRevocationChecker revocations;

    public JwtAuthenticationGlobalFilter(JwtVerifier verifier, ReactiveTokenRevocationChecker revocations) {
        this.verifier = verifier;
        this.revocations = revocations;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String requestId = UUID.randomUUID().toString();

        ServerHttpRequest.Builder builder = request.mutate()
                .headers(h -> {
                    h.remove(USER_ID_HEADER);
                    h.remove(USERNAME_HEADER);
                    h.set(REQUEST_ID_HEADER, requestId);
                });
        exchange.getResponse().getHeaders().set(REQUEST_ID_HEADER, requestId);

        if (request.getMethod() == HttpMethod.OPTIONS || isOpen(request)) {
            return chain.filter(exchange.mutate().request(builder.build()).build());
        }

        String authHeader = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return unauthorized(exchange);
        }
        return verifier.validate(authHeader.substring(7))
                .map(user -> revocations.isRevoked(user).flatMap(revoked -> revoked
                        ? unauthorized(exchange)
                        : chain.filter(exchange.mutate().request(builder
                                .header(USER_ID_HEADER, user.id().toString())
                                .header(USERNAME_HEADER, user.username())
                                .build()).build())))
                .orElseGet(() -> unauthorized(exchange));
    }

    private boolean isOpen(ServerHttpRequest request) {
        String path = request.getURI().getRawPath();
        return OPEN_ENDPOINTS.stream().anyMatch(e ->
                e.method().equals(request.getMethod()) && matcher.match(e.pattern(), path));
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        byte[] body = "{\"status\":401,\"title\":\"Unauthorized\",\"detail\":\"Geçerli bir oturum gerekli\"}"
                .getBytes(StandardCharsets.UTF_8);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(body)));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
