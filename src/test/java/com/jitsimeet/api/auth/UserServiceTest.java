package com.jitsimeet.api.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.jitsimeet.api.auth.dto.RegisterRequest;
import jakarta.validation.Validation;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.dao.DuplicateKeyException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class UserServiceTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    private UserService service;
    private UserMapper mapper;

    @BeforeEach
    void setUp() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        new org.springframework.jdbc.core.JdbcTemplate(dataSource).update("TRUNCATE TABLE admin_audit, user_session, user_account CASCADE");
        mapper = new UserMapper(dataSource);
        service = new UserService(mapper);
    }

    @Test
    void registrationNormalizesAccountAndCreatesPendingUserWithVerifiedBcryptHash() {
        var result = service.register(new RegisterRequest("  Alice ", "A-strong-password-123", "Alice", "爱丽丝"));
        var stored = service.findByNormalizedAccount(" ALICE ").orElseThrow();

        assertEquals("alice", stored.getNormalizedAccount());
        assertEquals(UserStatus.PENDING, stored.getStatus());
        assertEquals(UserRole.USER, stored.getRole());
        assertEquals("Alice", result.englishName());
        assertEquals("爱丽丝", result.chineseName());
        assertTrue(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(AuthProperties.BCRYPT_WORK_FACTOR)
            .matches("A-strong-password-123", stored.getPasswordHash()));
        assertFalse(result.toString().contains("A-strong-password-123"));
    }

    @Test
    void acceptsEightCharacterPasswordAndRejectsSevenCharacters() {
        service.register(new RegisterRequest("eightchar", "12345678", "Eight", "八位"));

        assertThrows(IllegalArgumentException.class,
            () -> service.register(new RegisterRequest("sevenchar", "1234567", "Seven", "七位")));
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        assertTrue(validator.validate(new RegisterRequest("sevenchar", "1234567", "Seven", "七位")).stream()
            .anyMatch(v -> v.getPropertyPath().toString().equals("password")));
    }

    @Test
    void rejectsMissingNamesAndAccountsWithInvalidCharacters() {
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        assertFalse(validator.validate(new RegisterRequest("alice", "A-strong-password-123", " ", "中文")).isEmpty());
        assertFalse(validator.validate(new RegisterRequest("bad account", "A-strong-password-123", "Alice", "中文")).isEmpty());
    }

    @Test
    void rejectsPasswordsLongerThanBcryptUtf8ByteLimit() {
        var password = "密".repeat(25);
        assertTrue(password.length() <= AuthProperties.PASSWORD_MAX_LENGTH);
        assertTrue(password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > AuthProperties.PASSWORD_MAX_LENGTH);
        assertThrows(IllegalArgumentException.class,
            () -> service.register(new RegisterRequest("unicode", password, "Unicode", "用户")));
    }

    @Test
    void duplicateAccountIsCaseInsensitiveAndNamesAreNotUnique() {
        service.register(new RegisterRequest("Alice", "A-strong-password-123", "Same", "同名"));
        var duplicate = assertThrows(DuplicateKeyException.class,
            () -> service.register(new RegisterRequest(" ALICE ", "A-strong-password-123", "Other", "其他")));
        assertTrue(duplicate.getMostSpecificCause().getMessage().contains("uk_user_account_normalized"));
        service.register(new RegisterRequest("bob", "A-strong-password-123", "Same", "同名"));
    }

    @Test
    void concurrentDuplicateAccountIsRejectedByDatabaseUniqueConstraint() throws Exception {
        var gate = new CountDownLatch(1);
        var successes = new AtomicInteger();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var failures = new java.util.concurrent.ConcurrentLinkedQueue<Throwable>();
            var a = pool.submit(() -> { registerRace(gate, successes, failures, "Race"); return null; });
            var b = pool.submit(() -> { registerRace(gate, successes, failures, " race "); return null; });
            gate.countDown(); a.get(); b.get();
            assertEquals(1, successes.get());
            assertEquals(1, failures.size());
            assertInstanceOf(DuplicateKeyException.class, failures.peek());
            assertTrue(failures.peek().getCause().getMessage().contains("uk_user_account_normalized"));
            assertEquals(1, mapper.countByNormalizedAccount("race"));
        } finally { pool.shutdownNow(); }
    }

    @Test
    void registrationDtoRejectsClientSuppliedRoleAndStatus() {
        assertThrows(Exception.class, () -> new ObjectMapper().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(
            "{\"account\":\"alice\",\"password\":\"A-strong-password-123\",\"englishName\":\"Alice\",\"chineseName\":\"爱丽丝\",\"role\":\"ADMIN\",\"status\":\"APPROVED\"}", RegisterRequest.class));
    }

    private RegisterRequest req(String account) { return new RegisterRequest(account, "A-strong-password-123", "Name", "姓名"); }

    private void registerRace(CountDownLatch gate, AtomicInteger successes,
                              java.util.concurrent.ConcurrentLinkedQueue<Throwable> failures, String account) throws Exception {
        gate.await();
        try { service.register(req(account)); successes.incrementAndGet(); }
        catch (DuplicateKeyException expected) { failures.add(expected); }
    }
}
