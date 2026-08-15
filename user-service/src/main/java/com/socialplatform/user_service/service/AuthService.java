package com.socialplatform.user_service.service;
import com.socialplatform.user_service.dto.*;
import com.socialplatform.user_service.entity.RefreshToken;
//import com.socialplatform.user_service.entity.User;
import com.socialplatform.user_service.entity.User;
import com.socialplatform.user_service.event.UserRegisteredEvent;
import com.socialplatform.user_service.exception.*;
import com.socialplatform.user_service.repository.RefreshTokenRepository;
import com.socialplatform.user_service.repository.UserRepository;
import com.socialplatform.user_service.security.JwtService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

@Service
public class AuthService {
private static final long REFRESH_TOKEN_TTL_DAYS=30;

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(UserRepository userRepository,RefreshTokenRepository refreshTokenRepository,PasswordEncoder passwordEncoder,
                       JwtService jwtService,ApplicationEventPublisher applicationEventPublisher
                       ){
    this.userRepository=userRepository;
    this.refreshTokenRepository=refreshTokenRepository;
    this.passwordEncoder=passwordEncoder;
    this.jwtService=jwtService;
    this.applicationEventPublisher=applicationEventPublisher;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request){
        if (userRepository.existsByUsername(request.username()))
            throw new ConflictException("bu kullanıcı adı zaten kullanılıyor");
        if(userRepository.existsByEmail(request.email()))
            throw  new ConflictException("bu e-posta zaten kayıtlı");

        User user = new User();
        user.setUsername(request.username());
        user.setEmail(request.email());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisplayName(request.displayName()!=null ? request.displayName() : request.username());
        user=userRepository.save(user);
        applicationEventPublisher.publishEvent(UserRegisteredEvent.of(user.getId(),user.getUsername(),user.getEmail()));
        return issueTokens(user);
    }
    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByUsernameOrEmail(request.usernameOrEmail())
                .orElseThrow(() -> new InvalidCredentialsException("Geçersiz kullanıcı adı veya şifre"));

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException("Geçersiz kullanıcı adı veya şifre");
        }
        if (user.getStatus() != User.UserStatus.ACTIVE) {
            throw new AccountNotActiveException("Hesap aktif değil: " + user.getStatus());
        }

        return issueTokens(user);
    }
    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request){
    String incominghash= hashToken(request.refreshToken());
    RefreshToken stored = refreshTokenRepository.findByTokenHash(incominghash).
            orElseThrow(()->new InvalidTokenException("geçersiz refresh token"));
    if(!stored.isValid()){
        throw new InvalidTokenException("refresh token süresi dolmuş veya iptal edilmiştir");
    }
    stored.revoke();  // rotation
    refreshTokenRepository.save(stored);
    return issueTokens(stored.getUser());
    }
    @Transactional
    public void logout(RefreshTokenRequest request){
        String hash = hashToken(request.refreshToken());
        refreshTokenRepository.findByTokenHash(hash)
                .ifPresent(token ->{token.revoke(); refreshTokenRepository.save(token);} );
    }

    private AuthResponse issueTokens(User user){
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getUsername());
        String rawRefreshToken= generateSecureRandomToken();
        String refreshHash= hashToken(rawRefreshToken);
        RefreshToken refreshToken = new RefreshToken(user,refreshHash,Instant.now().plusSeconds(REFRESH_TOKEN_TTL_DAYS*86400));
        refreshTokenRepository.save(refreshToken);
        return new AuthResponse(
         accessToken,rawRefreshToken,jwtService.getAccessTokenTtlSeconds(),user.getId(), user.getUsername());
    }
    private String generateSecureRandomToken() {
        byte[] bytes = new byte[64];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String token){
    try{
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        return Base64.getEncoder().encodeToString(digest.digest(token.getBytes()));

    }catch (Exception e){
        throw new IllegalStateException("token hash oluşturulamadı",e);
    }


    }










}
