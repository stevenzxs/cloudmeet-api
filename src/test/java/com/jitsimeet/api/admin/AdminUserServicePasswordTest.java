package com.jitsimeet.api.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AdminUserServicePasswordTest {

    @Test
    void generatedInitialPasswordsAreEightUnambiguousCharacters() {
        String allowed = "23456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz";
        for (int i = 0; i < 200; i++) {
            String password = AdminUserService.generateInitialPassword();
            assertEquals(8, password.length(), "password must be exactly 8 chars: " + password);
            for (char c : password.toCharArray()) {
                assertTrue(allowed.indexOf(c) >= 0, "ambiguous char '" + c + "' in " + password);
            }
        }
    }
}
