package com.jitsimeet.api.auth.dto;

import com.jitsimeet.api.auth.AuthProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.AssertTrue;

public record RegisterRequest(
    @NotBlank String account,
    @NotBlank @Size(min = 12, max = AuthProperties.PASSWORD_MAX_LENGTH) String password,
    @NotBlank @Size(max = AuthProperties.NAME_MAX_LENGTH) String englishName,
    @NotBlank @Size(max = AuthProperties.NAME_MAX_LENGTH) String chineseName
) {
    @AssertTrue(message = "account must be valid after trimming")
    public boolean isAccountValidAfterTrimming() {
        if (account == null) return true;
        var normalized = account.trim();
        return !normalized.isEmpty() && normalized.length() <= AuthProperties.ACCOUNT_MAX_LENGTH &&
            normalized.matches(AuthProperties.ACCOUNT_PATTERN);
    }
}
