package com.socialplatform.user_service.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users", uniqueConstraints = {
        @UniqueConstraint(columnNames = "username"),
        @UniqueConstraint(columnNames = "email")
})
public class User {
    @Id
    @GeneratedValue
private UUID id;
@Column(nullable = false,length = 30)
private String username;
@Column(nullable = false)
private String email;
@Column(name = "password_hash",nullable = false)
private String passwordHash;
@Column(name = "display_name")
private String displayName;

@Enumerated(EnumType.STRING)
@Column(nullable = false,length = 20)
private UserStatus status = UserStatus.ACTIVE;

@Column(name = "created_at",updatable = false,nullable = false)
private Instant createdAt=Instant.now();
@Version
    private Long version;

public enum UserStatus{ACTIVE,SUSPENDED,DELETED}
public User(){}

    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }
    public UserStatus getStatus() { return status; }
    public void setStatus(UserStatus status) { this.status = status; }
    public Instant getCreatedAt() { return createdAt; }


}
