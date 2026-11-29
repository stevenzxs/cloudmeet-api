package com.jitsimeet.api.auth.dto;

import com.jitsimeet.api.auth.AuthProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
    @NotBlank @Size(max = AuthProperties.ACCOUNT_MAX_LENGTH) @Pattern(regexp = AuthProperties.ACCOUNT_PATTERN) String account,
    @NotBlank @Size(min = 12, max = AuthProperties.PASSWORD_MAX_LENGTH) String password,
    @NotBlank @Size(max = AuthProperties.NAME_MAX_LENGTH) String englishName,
    @NotBlank @Size(max = AuthProperties.NAME_MAX_LENGTH) String chineseName
) { }
