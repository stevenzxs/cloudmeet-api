package com.jitsimeet.api.auth;

import com.jitsimeet.api.auth.dto.RegisterRequest;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.*;

class UserRegistrationValidationTest {
    private final UserService service = new UserService(new UserMapper(new DriverManagerDataSource()));

    @Test
    void trimsAccountBeforeDtoLengthValidation() {
        String paddedValidAccount = " ".repeat(20) + "a".repeat(AuthProperties.ACCOUNT_MAX_LENGTH) + " ".repeat(20);
        var request = new RegisterRequest(paddedValidAccount, "A-strong-password-123", "English", "中文");

        assertEquals(paddedValidAccount, request.account());
        assertTrue(Validation.buildDefaultValidatorFactory().getValidator().validate(request).isEmpty());
    }

    @Test
    void directServiceCallRejectsNullRequestAndNullFieldsWithoutThrowingNullPointer() {
        assertThrows(IllegalArgumentException.class, () -> service.register(null));
        assertThrows(IllegalArgumentException.class, () -> service.register(new RegisterRequest(null,
            "A-strong-password-123", "English", "中文")));
        assertThrows(IllegalArgumentException.class, () -> service.register(new RegisterRequest("alice",
            null, "English", "中文")));
        assertThrows(IllegalArgumentException.class, () -> service.register(new RegisterRequest("alice",
            "A-strong-password-123", null, "中文")));
        assertThrows(IllegalArgumentException.class, () -> service.register(new RegisterRequest("alice",
            "A-strong-password-123", "English", null)));
    }
}
