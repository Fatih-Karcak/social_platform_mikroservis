package com.socialplatform.api_gateway.config;

import com.socialplatform.api_gateway.filter.JwtAuthenticationGlobalFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.cloud.gateway.support.ipresolver.RemoteAddressResolver;
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.util.Optional;

@Configuration
public class GatewayRouteConfig {

    /**
     * Gateway önündeki güvenilir proxy sayısı (ör. nginx = 1). 0 ise X-Forwarded-For'a hiç güvenilmez,
     * aksi halde istemci sahte XFF ile rate limit'i atlatabilirdi.
     */
    @Value("${gateway.trusted-proxies:0}")
    private int trustedProxies;

    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder,
                                           RedisRateLimiter authRateLimiter,
                                           KeyResolver ipKeyResolver) {
        return builder.routes()
                // Kimlik doğrulama: IP başına sıkı limit (brute-force / credential stuffing'e karşı)
                .route("auth", r -> r.path("/api/v1/auth/**")
                        .filters(f -> f.requestRateLimiter(c -> c
                                .setRateLimiter(authRateLimiter)
                                .setKeyResolver(ipKeyResolver)))
                        .uri("lb://USER-SERVICE"))
                .route("users", r -> r.path("/api/v1/users/**")
                        .filters(f -> f.requestRateLimiter(c -> {}))
                        .uri("lb://USER-SERVICE"))
                .route("messaging", r -> r.path("/api/v1/conversations/**")
                        .filters(f -> f.requestRateLimiter(c -> {}))
                        .uri("lb://MESSAGING-SERVICE"))
                .route("messaging-ws", r -> r.path("/ws/chat/**")
                        .uri("lb://MESSAGING-SERVICE"))
                .route("feed", r -> r.path("/api/v1/posts/**")
                        .filters(f -> f.requestRateLimiter(c -> {}))
                        .uri("lb://FEED-SERVICE"))
                .route("notification", r -> r.path("/api/v1/notifications/**")
                        .filters(f -> f.requestRateLimiter(c -> {}))
                        .uri("lb://NOTIFICATION-SERVICE"))
                .route("notification-ws", r -> r.path("/ws/notifications/**")
                        .uri("lb://NOTIFICATION-SERVICE"))
                .route("media", r -> r.path("/api/v1/media/**")
                        .filters(f -> f.requestRateLimiter(c -> {}))
                        .uri("lb://MEDIA-SERVICE"))
                .build();
    }

    /** Genel API limiti: kullanıcı başına saniyede 20 istek, 40'lık patlama kapasitesi. */
    @Bean
    @Primary
    public RedisRateLimiter apiRateLimiter(@Value("${gateway.rate-limit.api.replenish:20}") int replenish,
                                           @Value("${gateway.rate-limit.api.burst:40}") int burst) {
        return new RedisRateLimiter(replenish, burst, 1);
    }

    /** Auth limiti: her istek 2 token harcar → kalıcı olarak ~30 istek/dk, 10 isteklik patlama. */
    @Bean
    public RedisRateLimiter authRateLimiter(@Value("${gateway.rate-limit.auth.replenish:1}") int replenish,
                                            @Value("${gateway.rate-limit.auth.burst:20}") int burst) {
        return new RedisRateLimiter(replenish, burst, 2);
    }

    @Bean
    public RemoteAddressResolver remoteAddressResolver() {
        return trustedProxies > 0
                ? XForwardedRemoteAddressResolver.maxTrustedIndex(trustedProxies)
                : new RemoteAddressResolver() {};
    }

    @Bean
    public KeyResolver ipKeyResolver(RemoteAddressResolver resolver) {
        return exchange -> Mono.justOrEmpty(Optional.ofNullable(resolver.resolve(exchange))
                .map(InetSocketAddress::getAddress)
                .map(a -> "ip:" + a.getHostAddress()));
    }

    /** Varsayılan anahtar: doğrulanmış kullanıcı (global JWT filtresi header'ı güvenle set eder), yoksa IP. */
    @Bean
    @Primary
    public KeyResolver userKeyResolver(KeyResolver ipKeyResolver) {
        return exchange -> {
            String userId = exchange.getRequest().getHeaders()
                    .getFirst(JwtAuthenticationGlobalFilter.USER_ID_HEADER);
            return userId != null ? Mono.just("user:" + userId) : ipKeyResolver.resolve(exchange);
        };
    }
}
