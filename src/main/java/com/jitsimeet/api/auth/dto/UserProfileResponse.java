package com.jitsimeet.api.auth.dto;

import com.jitsimeet.api.auth.UserRole;
import com.jitsimeet.api.auth.UserStatus;

import java.time.Instant;
import java.util.UUID;

public record UserProfileResponse(UUID id, String account, String englishName, String chineseName,
                                  UserStatus status, UserRole role, Instant createdAt) { }
