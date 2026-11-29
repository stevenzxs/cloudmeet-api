package com.jitsimeet.api.admin.dto;
import com.jitsimeet.api.auth.*;
import java.time.Instant;
import java.util.UUID;
public record AdminUserResponse(UUID id, String account, String englishName, String chineseName, UserStatus status, UserRole role, Instant createdAt, boolean mustChangePassword, String temporaryPassword) {
 public static AdminUserResponse from(UserAccount u) { return new AdminUserResponse(u.getId(),u.getAccount(),u.getEnglishName(),u.getChineseName(),u.getStatus(),u.getRole(),u.getCreatedAt(),u.isMustChangePassword(),null); }
}
