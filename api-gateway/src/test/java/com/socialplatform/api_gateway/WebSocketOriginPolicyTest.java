package com.socialplatform.api_gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regresyon: Spring Cloud Gateway 5.0.6 WebSocket el sıkışmasında Origin'i kendisi denetler. Yapılandırma eksikken
 * nginx arkasında (Host ≠ Origin) tüm gerçek zamanlı bağlantılar 403 alıyordu. İzinli origin geçmeli, yabancı origin
 * (siteler arası WebSocket ele geçirme, CSWSH) reddedilmelidir.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false",
        // Yük dengeleyici bir örnek bulmalı ki istek WebSocket filtresine (origin denetimi) ulaşsın; port kapalıdır,
        // origin'i kabul edilen el sıkışma bağlantıda başarısız olur ama 403 almaz.
        "spring.cloud.discovery.client.simple.instances.MESSAGING-SERVICE[0].uri=http://127.0.0.1:9",
        "CORS_ALLOWED_ORIGINS=https://app.example.test",
})
class WebSocketOriginPolicyTest {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void jwtKey(DynamicPropertyRegistry registry) throws Exception {
        var gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        String publicKey = Base64.getEncoder().encodeToString(gen.generateKeyPair().getPublic().getEncoded());
        registry.add("JWT_PUBLIC_KEYS", () -> publicKey);
    }

    @Test
    void handshakeFromConfiguredOriginPassesOriginCheckEvenWhenHostDiffers() throws Exception {
        assertThat(handshakeStatus("https://app.example.test", "gateway.internal")).isNotEqualTo(403);
    }

    @Test
    void handshakeFromForeignOriginIsRejected() throws Exception {
        assertThat(handshakeStatus("https://evil.example.test", "gateway.internal")).isEqualTo(403);
    }

    /** HttpClient Upgrade başlığını yasakladığı için el sıkışma ham HTTP/1.1 ile gönderilir. */
    private int handshakeStatus(String origin, String host) throws Exception {
        try (var socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10_000);
            OutputStream out = socket.getOutputStream();
            out.write(("GET /ws/chat HTTP/1.1\r\n"
                    + "Host: " + host + "\r\n"
                    + "Origin: " + origin + "\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            String statusLine = new BufferedReader(new InputStreamReader(socket.getInputStream(),
                    StandardCharsets.US_ASCII)).readLine();
            return Integer.parseInt(statusLine.split(" ")[1]);
        }
    }
}
