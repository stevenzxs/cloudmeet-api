package com.jitsimeet.api.admin.dto;

import com.jitsimeet.api.auth.AuthProperties;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;

public record AdminSetPasswordRequest(@NotBlank String password) {
    @AssertTrue(message = "Password must be 8-72 UTF-8 bytes")
    public boolean hasValidPasswordLength() {
        return password != null && password.length() >= 8 &&
            password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= AuthProperties.PASSWORD_MAX_LENGTH;
    }
}
