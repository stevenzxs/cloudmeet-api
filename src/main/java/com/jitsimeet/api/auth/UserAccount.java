package com.jitsimeet.api.auth;

import java.time.Instant;
import java.util.UUID;

public class UserAccount {
    private UUID id;
    private String account;
    private String normalizedAccount;
    private String passwordHash;
    private String englishName;
    private String chineseName;
    private UserStatus status;
    private UserRole role;
    private Instant createdAt;
    private Instant updatedAt;
    private boolean mustChangePassword;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getAccount() { return account; }
    public void setAccount(String account) { this.account = account; }
    public String getNormalizedAccount() { return normalizedAccount; }
    public void setNormalizedAccount(String normalizedAccount) { this.normalizedAccount = normalizedAccount; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getEnglishName() { return englishName; }
    public void setEnglishName(String englishName) { this.englishName = englishName; }
    public String getChineseName() { return chineseName; }
    public void setChineseName(String chineseName) { this.chineseName = chineseName; }
    public UserStatus getStatus() { return status; }
    public void setStatus(UserStatus status) { this.status = status; }
    public UserRole getRole() { return role; }
    public void setRole(UserRole role) { this.role = role; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public void setMustChangePassword(boolean mustChangePassword) { this.mustChangePassword = mustChangePassword; }
}
