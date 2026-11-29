package com.jitsimeet.api.admin.dto;
import jakarta.validation.constraints.NotBlank;
public record AdminCreateUserRequest(@NotBlank String account, @NotBlank String englishName, @NotBlank String chineseName) { }
