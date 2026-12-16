package com.jitsimeet.api.admin;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class AiProviderSettingsPersistenceTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    @Test void overrideUpsertAndClearPersistByProvider() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).load().migrate();
        var repository = new AiProviderSettingsRepository(new JdbcTemplate(source), new AdminAuditMapper(source));
        repository.upsert("asr", "apiKey", "only-asr-key", null);
        repository.upsert("minutes", "apiKey", "only-minutes-key", null);
        assertEquals("only-asr-key", repository.findProvider("asr").get("apiKey"));
        assertEquals("only-minutes-key", repository.findProvider("minutes").get("apiKey"));
        repository.clear("asr", null);
        assertTrue(repository.findProvider("asr").isEmpty());
        assertEquals("only-minutes-key", repository.findProvider("minutes").get("apiKey"));
    }
}
