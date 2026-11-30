package com.jitsimeet.api.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class ProductionConfigurationValidatorTest {
    @Test
    void validatesCompleteSettingsInProdAndProductionProfiles() {
        for (var profile : new String[]{"prod", "production"}) {
            var properties = properties("secure-random-secret");
            var environment = productionEnvironment(profile);
            assertDoesNotThrow(() -> new ProductionConfigurationValidator(properties, environment).validate());
        }
    }

    @Test
    void rejectsBlankAndPlaceholderSecretsInProduction() {
        for (var secret : new String[]{" ", " CHANGE-ME "}) {
            var validator = new ProductionConfigurationValidator(properties(secret), environment("prod"));
            assertThrows(IllegalStateException.class, validator::validate);
        }
    }

    @Test
    void rejectsMissingTokenSettingsAndNonPositiveTtlInProduction() {
        var properties = properties("secure-random-secret");
        properties.setAppId(" ");
        var validator = new ProductionConfigurationValidator(properties, environment("production"));
        assertThrows(IllegalStateException.class, validator::validate);

        properties = properties("secure-random-secret");
        properties.setDomain("");
        validator = new ProductionConfigurationValidator(properties, environment("prod"));
        var missingDomainValidator = validator;
        assertThrows(IllegalStateException.class, missingDomainValidator::validate);

        properties = properties("secure-random-secret");
        properties.setTtlHours(0);
        validator = new ProductionConfigurationValidator(properties, environment("prod"));
        var invalidTtlValidator = validator;
        assertThrows(IllegalStateException.class, invalidTtlValidator::validate);
    }

    @Test
    void allowsPlaceholderDefaultsOutsideProductionProfiles() {
        assertDoesNotThrow(() -> new ProductionConfigurationValidator(properties("change-me"), new MockEnvironment()).validate());
    }

    @Test
    void rejectsMissingProductionDatabaseAndRoleCheckSecrets() {
        for (var invalid : new String[]{"url", "username", "password", "role-check-secret"}) {
            var environment = productionEnvironment("prod");
            var key = switch (invalid) {
                case "url" -> "spring.datasource.url";
                case "username" -> "spring.datasource.username";
                case "password" -> "spring.datasource.password";
                default -> "jitsi-token.role-check-secret";
            };
            environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                    "invalid-override", java.util.Map.of(key, " ")));
            var validator = new ProductionConfigurationValidator(properties("secure-random-secret"), environment);
            assertThrows(IllegalStateException.class, validator::validate, invalid);
        }
    }

    private static JitsiTokenProperties properties(String secret) {
        var properties = new JitsiTokenProperties();
        properties.setAppId("app");
        properties.setAppSecret(secret);
        properties.setDomain("meet.example.test");
        properties.setTtlHours(24);
        properties.setRoleCheckSecret("role-secret");
        return properties;
    }

    private static MockEnvironment environment(String profile) {
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        return environment;
    }

    private static MockEnvironment productionEnvironment(String profile) {
        return environment(profile).withProperty("spring.datasource.url", "jdbc:postgresql://db.example.test/cloudmeet")
                .withProperty("spring.datasource.username", "cloudmeet")
                .withProperty("spring.datasource.password", "db-secret")
                .withProperty("jitsi-token.role-check-secret", "role-secret");
    }
}
