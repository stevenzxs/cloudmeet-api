package com.jitsimeet.api.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;
import jakarta.annotation.PostConstruct;

@Configuration
public class ProductionConfigurationValidator {
    private final JitsiTokenProperties properties;
    private final Environment environment;

    public ProductionConfigurationValidator(JitsiTokenProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @PostConstruct
    void validate() {
        if (!environment.acceptsProfiles(org.springframework.core.env.Profiles.of("prod", "production"))) return;

        String secret = properties.getAppSecret();
        if (isBlank(properties.getAppId()) || isBlank(secret) || "change-me".equalsIgnoreCase(secret.trim())
                || isBlank(properties.getDomain()) || properties.getTtlHours() <= 0
                || !StringUtils.hasText(environment.getProperty("spring.datasource.url"))
                || !StringUtils.hasText(environment.getProperty("spring.datasource.username"))
                || !StringUtils.hasText(environment.getProperty("spring.datasource.password"))
                || !StringUtils.hasText(environment.getProperty("jitsi-token.role-check-secret"))) {
            throw new IllegalStateException("Production Jitsi token configuration is missing or invalid");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
