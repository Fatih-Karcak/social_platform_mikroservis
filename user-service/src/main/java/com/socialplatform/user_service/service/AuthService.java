package com.socialplatform.user_service.service;

import com.socialplatform.user_service.dto.AuthResponse;
import com.socialplatform.user_service.dto.LoginRequest;
import com.socialplatform.user_service.dto.RegisterRequest;
import com.socialplatform.user_service.dto.UserSummary;
import com.socialplatform.user_service.entity.RefreshToken;
import com.socialplatform.user_service.entity.User;
import com.socialplatform.user_service.event.UserEvents;
import com.socialplatform.user_service.exception.AccountNotActiveException;
import com.socialplatform.user_service.exception.ConflictException;
import com.socialplatform.user_service.exception.InvalidCredentialsException;
import com.socialplatform.user_service.exception.InvalidTokenException;
import com.socialplatform.user_service.repository.RefreshTokenRepository;
import com.socialplatform.user_service.repository.UserRepository;
import com.socialplatform.common.security.JwtIssuer;
import com.socialplatform.common.security.TokenRevocationStore;
import com.socialplatform.user_service.event.UserEventOutbox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String INVALID_CREDENTIALS = "Geçersiz kullanıcı adı veya şifre";
    /**
     * Aynı anda iki sekme/istek aynı refresh token'ı gönderirse (ağ yarışı) bu meşru bir durumdur.
     * Rotation'dan sonraki kısa pencerede, aile hâlâ aktifse yeniden kullanım hırsızlık sayılmaz
     * (Auth0 "reuse interval" yaklaşımı). Logout sonrası aile aktif olmadığından pencere işe yaramaz.
     */
    static final Duration ROTATION_GRACE = Duration.ofSeconds(10);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtIssuer jwtIssuer;
    private final UserEventOutbox events;
    private final TokenRevocationStore revocations;
    private final Duration refreshTtl;
    private final SecureRandom secureRandom = new SecureRandom();
    /** Kullanıcı bulunamadığında da bcrypt çalıştırılır: yanıt süresinden kullanıcı varlığı anlaşılamaz. */
    private final String dummyHash;

    public AuthService(UserRepository userRepository,
                       RefreshTokenRepository refreshTokenRepository,
                       PasswordEncoder passwordEncoder,
                       JwtIssuer jwtIssuer,
                       UserEventOutbox events,
                       TokenRevocationStore revocations,
                       @Value("${security.refresh-token.ttl:P30D}") Duration refreshTtl) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtIssuer = jwtIssuer;
        this.events = events;
        this.revocations = revocations;
        this.refreshTtl = refreshTtl;
        this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** Access token gövdede, ham refresh token yalnızca cookie'ye yazılmak üzere ayrı döner. */
    public record AuthResult(AuthResponse response, String refreshToken) {}

    @Transactional
    public AuthResult register(RegisterRequest request) {
        String username = request.username().trim();
        String email = request.email().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw new ConflictException("Bu kullanıcı adı zaten kullanılıyor");
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Bu e-posta zaten kayıtlı");
        }

        String displayName = request.displayName() == null || request.displayName().isBlank()
                ? username : request.displayName().trim();
        User user = userRepository.saveAndFlush(
                new User(username, email, passwordEncoder.encode(request.password()), displayName));

        // Olay aynı transaction'da outbox'a yazılır; Kafka'ya relay commit sonrası taşır. E-posta event'e konmaz (PII).
        events.registered(UserEvents.UserRegisteredEvent.of(user.getId(), user.getUsername()));
        return issueTokens(user, UUID.randomUUID());
    }

    @Transactional
    public AuthResult login(LoginRequest request) {
        User user = userRepository.findByUsernameOrEmail(request.usernameOrEmail().trim()).orElse(null);
        String hash = user != null ? user.getPasswordHash() : dummyHash;
        boolean passwordOk = passwordEncoder.matches(request.password(), hash);

        if (user == null || !passwordOk) {
            throw new InvalidCredentialsException(INVALID_CREDENTIALS);
        }
        if (!user.isActive()) {
            throw new AccountNotActiveException("Hesap aktif değil");
        }
        return issueTokens(user, UUID.randomUUID());
    }

    /**
     * Refresh token rotation + reuse detection:
     * her kullanımda eski token iptal edilir ve aynı aileden yenisi üretilir.
     * Daha önce iptal edilmiş bir token tekrar gelirse token çalınmış kabul edilir ve tüm aile iptal edilir.
     */
    @Transactional(noRollbackFor = InvalidTokenException.class)
    public AuthResult refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new InvalidTokenException("Oturum bulunamadı");
        }
        RefreshToken stored = refreshTokenRepository.findByTokenHash(hashToken(rawRefreshToken))
                .orElseThrow(() -> new InvalidTokenException("Geçersiz oturum"));

        if (stored.isRevoked()) {
            if (stored.wasRotatedWithin(ROTATION_GRACE)
                    && refreshTokenRepository.existsByFamilyIdAndRevokedFalseAndExpiresAtAfter(
                    stored.getFamilyId(), Instant.now())
                    && stored.getUser().isActive()) {
                log.debug("Grace süresi içinde eşzamanlı refresh, family={}", stored.getFamilyId());
                return issueTokens(stored.getUser(), stored.getFamilyId());
            }
            int revoked = refreshTokenRepository.revokeFamily(stored.getFamilyId(), Instant.now());
            log.warn("Refresh token yeniden kullanımı tespit edildi! userId={}, family={}, iptal edilen={}",
                    stored.getUser().getId(), stored.getFamilyId(), revoked);
            // Saldırganın elindeki access token da süresini beklemeden geçersiz olur.
            // Meşru cihazlar kendi (çalınmamış) refresh token aileleriyle sessizce yeni token alır.
            revokeAccessTokensQuietly(stored.getUser().getId());
            throw new InvalidTokenException("Oturum geçersiz kılındı, lütfen tekrar giriş yapın");
        }
        if (stored.isExpired()) {
            throw new InvalidTokenException("Oturum süresi doldu");
        }
        User user = stored.getUser();
        if (!user.isActive()) {
            refreshTokenRepository.revokeFamily(stored.getFamilyId(), Instant.now());
            throw new InvalidTokenException("Hesap aktif değil");
        }

        stored.rotate();
        return issueTokens(user, stored.getFamilyId());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokenRepository.findByTokenHash(hashToken(rawRefreshToken))
                .ifPresent(token -> refreshTokenRepository.revokeFamily(token.getFamilyId(), Instant.now()));
    }

    /** Tüm cihazlardan çıkış. */
    @Transactional
    public void logoutAll(UUID userId) {
        refreshTokenRepository.revokeAllForUser(userId, Instant.now());
        // Açık oturumlardaki access token'lar ve WebSocket bağlantıları da anında geçersiz
        revocations.revokeAllIssuedBefore(userId, Instant.now(), accessTokenRetention());
    }

    private Duration accessTokenRetention() {
        return Duration.ofSeconds(jwtIssuer.ttlSeconds() + 60);
    }

    private void revokeAccessTokensQuietly(UUID userId) {
        try {
            revocations.revokeAllIssuedBefore(userId, Instant.now(), accessTokenRetention());
        } catch (RuntimeException e) {
            // Refresh ailesi yine de iptal edilir (transaction geri alınmaz); access token'lar en geç süresinde düşer
            log.error("Access token iptali kaydedilemedi, userId={}", userId, e);
        }
    }

    /** Süresi 7 günden uzun süre önce dolmuş token kayıtlarını temizler (tablo şişmesini önler). */
    @Scheduled(cron = "${security.refresh-token.cleanup-cron:0 17 3 * * *}")
    @Transactional
    public void purgeExpiredTokens() {
        int deleted = refreshTokenRepository.deleteExpiredBefore(Instant.now().minus(Duration.ofDays(7)));
        if (deleted > 0) {
            log.info("{} adet süresi dolmuş refresh token silindi", deleted);
        }
    }

    public Duration getRefreshTtl() {
        return refreshTtl;
    }

    private AuthResult issueTokens(User user, UUID familyId) {
        String accessToken = jwtIssuer.issue(user.getId(), user.getUsername());
        String rawRefreshToken = generateSecureRandomToken();
        refreshTokenRepository.save(new RefreshToken(
                user, hashToken(rawRefreshToken), familyId, Instant.now().plus(refreshTtl)));
        var body = new AuthResponse(accessToken, jwtIssuer.ttlSeconds(), UserSummary.from(user));
        return new AuthResult(body, rawRefreshToken);
    }

    private String generateSecureRandomToken() {
        byte[] bytes = new byte[48];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return Base64.getEncoder().encodeToString(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 mevcut değil", e);
        }
    }
}
