package com.jitsimeet.api.auth;

import com.jitsimeet.api.config.PostgresIntegrationTestSupport;
import com.jitsimeet.api.JitsiMeetApiApplication;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@org.springframework.test.context.ContextConfiguration(classes = JitsiMeetApiApplication.class)
class ActuatorSecurityIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PostgresSessionRepository sessions;

    private UUID insertUser(String account, String role) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name,status,role) VALUES (?,?,?,?,?,?,'APPROVED',?)",
            id, account, account, "$2a$12$test", "Test", "测试", role);
        return id;
    }

    private Cookie sessionCookie(UUID userId) {
        var sessionId = SessionCookieService.newSessionId();
        sessions.create(sessionId, userId, Instant.now().plus(1, ChronoUnit.HOURS));
        return new Cookie(SessionCookieService.COOKIE_NAME, sessionId);
    }

    @Test
    void actuatorHealthRequiresAdminRole() throws Exception {
        jdbc.execute("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        var adminId = insertUser("admin", "ADMIN");
        var userId = insertUser("plain.user", "USER");

        mvc.perform(get("/actuator/health")).andExpect(status().is4xxClientError());
        mvc.perform(get("/actuator/health").cookie(sessionCookie(userId))).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/health").cookie(sessionCookie(adminId))).andExpect(status().isOk());
    }
}
