package com.socialplatform.api_gateway.config;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


@Configuration
public class GatewayRouteConfig {
    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder) {
        return builder.routes()
                .route("user-service", r -> r.path("/api/v1/auth/**")
                        .uri("lb://USER-SERVICE")) // lb:// = Eureka üzerinden load-balanced çağrı
                .route("messaging-service", r -> r.path("/api/v1/conversations/**", "/ws/**")
                        .uri("lb://MESSAGING-SERVICE"))
                .route("feed-service", r -> r.path("/api/v1/posts/**")
                        .uri("lb://FEED-SERVICE"))
                .route("notification-service", r -> r.path("/api/v1/notifications/**", "/ws-notifications/**")
                        .uri("lb://NOTIFICATION-SERVICE"))
                .route("media-service", r -> r.path("/api/v1/media/**")
                        .uri("lb://MEDIA-SERVICE"))
                .build();
    }
}
