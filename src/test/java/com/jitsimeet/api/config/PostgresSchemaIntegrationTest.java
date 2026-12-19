package com.jitsimeet.api.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
class PostgresSchemaIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16.6-alpine");

    @Test
    void freshMigrationCreatesLegacyAndIdentityTablesAndPreservesMapperDataTypes() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);

        Set<String> tables = jdbc.queryForList("SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class)
            .stream().collect(Collectors.toSet());
        assertTrue(tables.containsAll(Set.of("meeting", "meeting_transcript_segment", "meeting_creator_recovery", "host_transfer_operation",
            "meeting_host_authority", "creator_host_reclaim", "host_transfer_recovery_audit", "meeting_banner",
            "user_account", "user_session", "admin_audit", "service_status", "lifecycle_event", "lifecycle_instance")), "all baseline tables must be migrated");

        Set<String> meetingColumns = jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'meeting'",
            String.class).stream().collect(Collectors.toSet());
        assertTrue(meetingColumns.containsAll(Set.of("creator_id", "ownership_source")),
            "legacy creator identity and explicit migration ownership provenance must coexist");

        jdbc.update("INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at, creator_id, ownership_source) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            "legacy-owner", "legacy-room", "legacy subject", Timestamp.from(Instant.parse("2026-11-29T12:34:56Z")),
            Timestamp.from(Instant.parse("2026-11-29T13:34:56Z")), "ENDED", "", Timestamp.from(Instant.parse("2026-11-29T12:34:56Z")),
            "admin-id", "LEGACY_MIGRATION");
        var provenance = jdbc.queryForMap("SELECT creator_id, ownership_source FROM meeting WHERE id = 'legacy-owner'");
        assertEquals("admin-id", provenance.get("creator_id"));
        assertEquals("LEGACY_MIGRATION", provenance.get("ownership_source"));

        Set<String> indexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class)
            .stream().collect(Collectors.toSet());
        assertTrue(indexes.contains("uk_meeting_room_name"));
        assertTrue(indexes.contains("idx_meeting_visible_time"));
        Set<String> flywayVersions = jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success = TRUE", String.class)
            .stream().collect(Collectors.toSet());
        assertEquals(Set.of("1", "2", "3", "4", "5", "6", "8", "9", "10", "11", "12", "13", "14", "15", "16"), flywayVersions,
            "migration versions must include transcript storage, disclosure, scheduler state, admin AI settings, finalized meeting minutes, AI guard removal, and speaker name");
        Set<String> segmentColumns = jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'meeting_transcript_segment'",
            String.class).stream().collect(Collectors.toSet());
        assertTrue(segmentColumns.contains("speaker_name"), "V16 must add speaker_name to transcript segments");
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM pg_trigger WHERE tgname = 'guard_service_plan_update_during_running_meeting'", Integer.class),
            "running-meeting AI settings trigger must be removed by V15");
        Set<String> minutesColumns = jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'meeting_minutes'",
            String.class).stream().collect(Collectors.toSet());
        assertTrue(minutesColumns.containsAll(Set.of("disclosed_at", "last_segment_at", "last_segment_id", "processing",
            "processing_at", "processing_generation")), "minutes disclosure and scheduler columns must be migrated");
        Set<String> transcriptIndexes = jdbc.queryForList("SELECT indexname FROM pg_indexes WHERE schemaname = 'public' AND tablename = 'meeting_transcript_segment'", String.class)
            .stream().collect(Collectors.toSet());
        assertTrue(transcriptIndexes.contains("idx_meeting_transcript_expiry"));
        assertTrue(jdbc.queryForObject("SELECT count(*) FROM information_schema.check_constraints WHERE constraint_name = 'meeting_host_authority_state_check'", Integer.class) > 0);

        Instant instant = Instant.parse("2026-11-29T12:34:56.123456Z");
        jdbc.update("INSERT INTO meeting(id, room_name, subject, scheduled_start_time, scheduled_end_time, status, join_url, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
            "id", "room", "subject", Timestamp.from(instant), Timestamp.from(instant), "SCHEDULED", "", Timestamp.from(instant));
        assertEquals(instant, jdbc.queryForObject("SELECT scheduled_start_time FROM meeting WHERE id = 'id'", Timestamp.class).toInstant());

        jdbc.update("INSERT INTO meeting_banner(room_name, visible, updated_at) VALUES (?, ?, ?)", "room", true, 1732874096123L);
        var banner = jdbc.queryForMap("SELECT visible, updated_at FROM meeting_banner WHERE room_name = 'room'");
        assertEquals(true, banner.get("visible"));
        assertEquals(1732874096123L, ((Number) banner.get("updated_at")).longValue());
    }

    @Test
    void approvalCannotTransitionRejectedAccountBackToApproved() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        var adminId=UUID.randomUUID(); var pendingId=UUID.randomUUID(); var rejectedId=UUID.randomUUID();
        insertUser(jdbc,adminId,"admin","ADMIN","APPROVED");
        insertUser(jdbc,pendingId,"pending","USER","PENDING");
        insertUser(jdbc,rejectedId,"rejected","USER","REJECTED");
        var mapper=new com.jitsimeet.api.auth.AdminUserMapper(dataSource);

        assertEquals(1,mapper.updateStatus(pendingId,com.jitsimeet.api.auth.UserStatus.APPROVED,adminId));
        assertEquals(0,mapper.updateStatus(rejectedId,com.jitsimeet.api.auth.UserStatus.APPROVED,adminId),"rejected accounts must not bypass the explicit review lifecycle");
        assertEquals("REJECTED",jdbc.queryForObject("SELECT status FROM user_account WHERE id=?",String.class,rejectedId));
    }

    @Test
    void concurrentDisableCannotRemoveEveryEnabledAdmin() throws Exception {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        var adminId=UUID.randomUUID();
        var mapper=new com.jitsimeet.api.auth.AdminUserMapper(dataSource);
        // Two independent transactions race to disable the two enabled admins.
        var secondAdminId=UUID.randomUUID(); insertUser(jdbc,secondAdminId,"admin.two","ADMIN","APPROVED");
        insertUser(jdbc,adminId,"admin.one","ADMIN","APPROVED");
        var start=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var one=pool.submit(()->disableWhenReleased(dataSource,mapper,adminId,secondAdminId,start));
            var two=pool.submit(()->disableWhenReleased(dataSource,mapper,secondAdminId,adminId,start));
            start.countDown();
            int resultOne=one.get(); int resultTwo=two.get();
            assertEquals(1,(resultOne==1?1:0)+(resultTwo==1?1:0),"only one concurrent last-admin disable may commit");
            assertEquals(1,jdbc.queryForObject("SELECT count(*) FROM user_account WHERE role='ADMIN' AND status='APPROVED'",Integer.class));
        } finally { pool.shutdownNow(); }
    }

    private static int disableWhenReleased(javax.sql.DataSource dataSource,com.jitsimeet.api.auth.AdminUserMapper mapper,
                                           UUID target,UUID other,java.util.concurrent.CountDownLatch start) {
        var tx=new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource);
        var template=new org.springframework.transaction.support.TransactionTemplate(tx);
        return template.execute(status->{
            try { start.await(); } catch(InterruptedException ex) { Thread.currentThread().interrupt(); throw new RuntimeException(ex); }
            return mapper.updateStatus(target,com.jitsimeet.api.auth.UserStatus.DISABLED,other);
        });
    }

    private static void insertUser(JdbcTemplate jdbc,UUID id,String account,String role,String status) {
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name,status,role) VALUES (?,?,?,?,?,?,?,?)",
            id,account,account,"$2a$12$test","Test","测试",status,role);
    }

    @Test
    void deletingUserNullsAuditReferencesInsteadOfViolatingForeignKeys() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        var adminId = UUID.randomUUID(); var targetId = UUID.randomUUID();
        insertUser(jdbc, adminId, "admin", "ADMIN", "APPROVED");
        insertUser(jdbc, targetId, "target", "USER", "APPROVED");
        jdbc.update("INSERT INTO admin_audit(id, actor_user_id, target_user_id, action) VALUES (?, ?, ?, ?)",
            UUID.randomUUID(), targetId, adminId, "USER_CREATED");
        jdbc.update("INSERT INTO admin_audit(id, actor_user_id, target_user_id, action) VALUES (?, ?, ?, ?)",
            UUID.randomUUID(), adminId, targetId, "USER_DISABLED");
        jdbc.update("INSERT INTO user_session(id, user_id, session_id_hash, expires_at) VALUES (?, ?, ?, now() + interval '1 hour')",
            UUID.randomUUID(), targetId, "hash-" + targetId);

        jdbc.update("DELETE FROM user_session WHERE user_id = ?", targetId);
        jdbc.update("DELETE FROM user_account WHERE id = ?", targetId);

        var rows = jdbc.queryForList("SELECT actor_user_id, target_user_id, action FROM admin_audit ORDER BY created_at");
        assertEquals(2, rows.size(), "audit rows must be preserved on user deletion");
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM admin_audit WHERE actor_user_id IS NULL OR target_user_id IS NULL", Integer.class),
            "both audit rows must have nulled references to the deleted user");
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM admin_audit WHERE actor_user_id = ?", Integer.class, adminId),
            "unrelated admin reference stays intact");
    }
}
