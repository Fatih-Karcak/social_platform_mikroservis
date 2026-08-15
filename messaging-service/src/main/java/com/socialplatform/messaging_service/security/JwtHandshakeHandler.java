package com.socialplatform.messaging_service.security;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.security.Principal;
import java.util.Map;

public class JwtHandshakeHandler extends DefaultHandshakeHandler {

    @Override
    protected Principal determineUser(ServerHttpRequest request, WebSocketHandler wsHandler,
                                      Map<String, Object> attributes) {
        // JwtHandshakeInterceptor'ın attributes map'ine koyduğu userId'yi burada okuyoruz
        Object userId = attributes.get("userId");
        if (userId == null) {
            return super.determineUser(request, wsHandler, attributes); // fallback: anonim
        }
        return new UserPrincipal(userId.toString());
    }
}