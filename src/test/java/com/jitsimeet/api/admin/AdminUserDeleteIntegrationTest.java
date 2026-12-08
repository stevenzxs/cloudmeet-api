package com.jitsimeet.api.admin;

import com.jitsimeet.api.config.PostgresIntegrationTestSupport;
import com.jitsimeet.api.JitsiMeetApiApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@org.springframework.test.context.ContextConfiguration(classes = JitsiMeetApiApplication.class)
class AdminUserDeleteIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired AdminUserService service;
    @Autowired JdbcTemplate jdbc;

    private UUID insertUser(String account, String role, String status, UUID rejectedBy, UUID disabledBy) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name,status,role,rejected_by,disabled_by) VALUES (?,?,?,?,?,?,?,?,?,?)",
            id, account, account, "$2a$12$test", "Test", "测试", status, role, rejectedBy, disabledBy);
        return id;
    }

    @Test
    void deletingAdminWithModerationHistoryAndBootstrapMetadataSucceeds() {
        jdbc.execute("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        var adminA = insertUser("admin.a", "ADMIN", "APPROVED", null, null);
        var adminB = insertUser("admin.b", "ADMIN", "APPROVED", null, null);
        var rejectedUser = insertUser("rejected.user", "USER", "REJECTED", adminA, null);
        var disabledUser = insertUser("disabled.user", "USER", "DISABLED", null, adminA);
        jdbc.update("INSERT INTO admin_bootstrap_metadata(id, admin_user_id) VALUES (1, ?)", adminA);
        jdbc.update("INSERT INTO admin_audit(id, actor_user_id, target_user_id, action) VALUES (?,?,?,?)",
            UUID.randomUUID(), adminB, adminA, "USER_DISABLED");
        jdbc.update("INSERT INTO user_session(id, user_id, session_id_hash, expires_at) VALUES (?,?,?,now() + interval '1 hour')",
            UUID.randomUUID(), adminA, "hash-admin-a");

        service.delete(adminB, adminA);

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM user_account WHERE id=?", Integer.class, adminA));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM user_session WHERE session_id_hash='hash-admin-a'", Integer.class), "sessions cleaned");
        assertNull(jdbc.queryForObject("SELECT rejected_by FROM user_account WHERE id=?", UUID.class, rejectedUser));
        assertNull(jdbc.queryForObject("SELECT disabled_by FROM user_account WHERE id=?", UUID.class, disabledUser));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM admin_bootstrap_metadata WHERE id=1 AND admin_user_id IS NULL", Integer.class),
            "bootstrap metadata row preserved with nulled reference");
        var auditRows = jdbc.queryForObject("SELECT count(*) FROM admin_audit", Integer.class);
        assertEquals(2, auditRows, "historical + deletion audit rows preserved");
        var details = jdbc.queryForObject("SELECT details::text FROM admin_audit WHERE action='USER_DELETED'", String.class);
        assertNotNull(details);
        assertTrue(details.contains("admin.a"), "delete audit keeps the deleted account identity: " + details);
        assertTrue(details.contains(adminA.toString()), "delete audit keeps the deleted user id: " + details);
    }

    @Test
    void deletingPlainUserWithAuditHistorySucceeds() {
        jdbc.execute("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        var admin = insertUser("admin", "ADMIN", "APPROVED", null, null);
        var user = insertUser("plain.user", "USER", "APPROVED", null, null);
        jdbc.update("INSERT INTO admin_audit(id, actor_user_id, target_user_id, action) VALUES (?,?,?,?)",
            UUID.randomUUID(), admin, user, "USER_CREATED");

        service.delete(admin, user);

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM user_account WHERE id=?", Integer.class, user));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM admin_audit WHERE target_user_id IS NULL AND action='USER_CREATED'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM admin_audit WHERE action='USER_DELETED'", Integer.class));
    }
}
