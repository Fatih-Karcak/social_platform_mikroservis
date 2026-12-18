package com.socialplatform.user_service.service;

import com.socialplatform.user_service.dto.LoginRequest;
import com.socialplatform.user_service.dto.RegisterRequest;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AuthServiceTest {

    private final UserRepository users = mock(UserRepository.class);
    private final RefreshTokenRepository tokens = mock(RefreshTokenRepository.class);
    private final UserEventOutbox events = mock(UserEventOutbox.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final JwtIssuer jwt = testIssuer();
    private AuthService service;

    @BeforeEach
    void setUp() {
        service = new AuthService(users, tokens, encoder, jwt, events, revocations, Duration.ofDays(30));
        when(tokens.save(any(RefreshToken.class))).thenAnswer(i -> i.getArgument(0));
    }

    static JwtIssuer testIssuer() {
        try {
            var gen = java.security.KeyPairGenerator.getInstance("EC");
            gen.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
            var kp = gen.generateKeyPair();
            return new JwtIssuer(kp.getPrivate(), kp.getPublic(), 900, java.time.Clock.systemUTC());
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private User user(String username, String rawPassword) {
        User u = new User(username, username + "@example.com", encoder.encode(rawPassword), username);
        ReflectionTestUtils.setField(u, "id", UUID.randomUUID());
        return u;
    }

    @Test
    void registerNormalizesEmailAndPublishesEventWithoutEmail() {
        when(users.saveAndFlush(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0);
            ReflectionTestUtils.setField(u, "id", UUID.randomUUID());
            return u;
        });

        var result = service.register(new RegisterRequest("ali", "  Ali@Example.COM ", "Passw0rd!", null));

        assertThat(result.refreshToken()).isNotBlank();
        assertThat(result.response().user().username()).isEqualTo("ali");
        verify(users).saveAndFlush(argThat(u -> u.getEmail().equals("ali@example.com")));
        verify(events).registered(any(UserEvents.UserRegisteredEvent.class));
    }

    @Test
    void registerRejectsDuplicateUsernameCaseInsensitive() {
        when(users.existsByUsernameIgnoreCase("Ali")).thenReturn(true);
        assertThatThrownBy(() -> service.register(new RegisterRequest("Ali", "a@b.com", "Passw0rd!", null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void loginWithUnknownUserFailsWithGenericMessage() {
        when(users.findByUsernameOrEmail("ghost")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.login(new LoginRequest("ghost", "x")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Geçersiz kullanıcı adı veya şifre");
    }

    @Test
    void loginWithWrongPasswordFails() {
        User u = user("ali", "Correct1");
        when(users.findByUsernameOrEmail("ali")).thenReturn(Optional.of(u));
        assertThatThrownBy(() -> service.login(new LoginRequest("ali", "Wrong1")))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void loginRejectsSuspendedAccount() {
        User u = user("ali", "Correct1");
        u.setStatus(User.UserStatus.SUSPENDED);
        when(users.findByUsernameOrEmail("ali")).thenReturn(Optional.of(u));
        assertThatThrownBy(() -> service.login(new LoginRequest("ali", "Correct1")))
                .isInstanceOf(AccountNotActiveException.class);
    }

    @Test
    void refreshRotatesTokenWithinSameFamily() {
        User u = user("ali", "Correct1");
        UUID family = UUID.randomUUID();
        RefreshToken stored = new RefreshToken(u, AuthService.hashToken("raw"), family, Instant.now().plusSeconds(60));
        when(tokens.findByTokenHash(AuthService.hashToken("raw"))).thenReturn(Optional.of(stored));

        var result = service.refresh("raw");

        assertThat(stored.isRevoked()).isTrue();
        assertThat(result.refreshToken()).isNotEqualTo("raw");
        verify(tokens).save(argThat(t -> t.getFamilyId().equals(family) && !t.isRevoked()));
    }

    @Test
    void reuseOfRevokedTokenRevokesWholeFamily() {
        User u = user("ali", "Correct1");
        UUID family = UUID.randomUUID();
        RefreshToken stolen = new RefreshToken(u, AuthService.hashToken("raw"), family, Instant.now().plusSeconds(60));
        stolen.revoke();
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(stolen));

        assertThatThrownBy(() -> service.refresh("raw")).isInstanceOf(InvalidTokenException.class);
        verify(tokens).revokeFamily(eq(family), any(Instant.class));
        verify(tokens, never()).save(any());
        // Güvenlik regresyonu: saldırganın elindeki access token da anında iptal edilmeli
        verify(revocations).revokeAllIssuedBefore(eq(u.getId()), any(Instant.class), any(Duration.class));
    }

    @Test
    void theftDetectionStillRevokesFamilyWhenRevocationStoreIsDown() {
        User u = user("ali", "Correct1");
        UUID family = UUID.randomUUID();
        RefreshToken stolen = new RefreshToken(u, AuthService.hashToken("raw"), family, Instant.now().plusSeconds(60));
        stolen.revoke();
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(stolen));
        org.mockito.Mockito.doThrow(new IllegalStateException("redis down"))
                .when(revocations).revokeAllIssuedBefore(any(), any(), any());

        assertThatThrownBy(() -> service.refresh("raw")).isInstanceOf(InvalidTokenException.class);
        verify(tokens).revokeFamily(eq(family), any(Instant.class));
    }

    @Test
    void logoutAllRevokesRefreshAndAccessTokens() {
        UUID userId = UUID.randomUUID();
        service.logoutAll(userId);
        verify(tokens).revokeAllForUser(eq(userId), any(Instant.class));
        verify(revocations).revokeAllIssuedBefore(eq(userId), any(Instant.class),
                argThat(d -> d.compareTo(Duration.ofSeconds(900)) > 0));
    }

    @Test
    void concurrentRefreshWithinGraceWindowIsTolerated() {
        User u = user("ali", "Correct1");
        UUID family = UUID.randomUUID();
        RefreshToken justRotated = new RefreshToken(u, AuthService.hashToken("raw"), family, Instant.now().plusSeconds(60));
        justRotated.rotate();
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(justRotated));
        when(tokens.existsByFamilyIdAndRevokedFalseAndExpiresAtAfter(eq(family), any())).thenReturn(true);

        var result = service.refresh("raw");

        assertThat(result.refreshToken()).isNotBlank();
        verify(tokens, never()).revokeFamily(any(), any());
    }

    @Test
    void rotatedTokenReplayAfterLogoutIsTreatedAsTheft() {
        User u = user("ali", "Correct1");
        UUID family = UUID.randomUUID();
        RefreshToken justRotated = new RefreshToken(u, AuthService.hashToken("raw"), family, Instant.now().plusSeconds(60));
        justRotated.rotate();
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(justRotated));
        when(tokens.existsByFamilyIdAndRevokedFalseAndExpiresAtAfter(eq(family), any())).thenReturn(false);

        assertThatThrownBy(() -> service.refresh("raw")).isInstanceOf(InvalidTokenException.class);
        verify(tokens).revokeFamily(eq(family), any(Instant.class));
    }

    @Test
    void expiredRefreshTokenIsRejected() {
        User u = user("ali", "Correct1");
        RefreshToken old = new RefreshToken(u, AuthService.hashToken("raw"), UUID.randomUUID(), Instant.now().minusSeconds(1));
        when(tokens.findByTokenHash(anyString())).thenReturn(Optional.of(old));

        assertThatThrownBy(() -> service.refresh("raw")).isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void missingRefreshCookieIsRejected() {
        assertThatThrownBy(() -> service.refresh(null)).isInstanceOf(InvalidTokenException.class);
    }
}
