package com.jitsimeet.api.auth;

import com.jitsimeet.api.config.PostgresIntegrationTestSupport;
import com.jitsimeet.api.JitsiMeetApiApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@org.springframework.test.context.ContextConfiguration(classes = JitsiMeetApiApplication.class)
class AdminUserMapperIntegrationTest extends PostgresIntegrationTestSupport {
    @Autowired JdbcTemplate jdbc;

    @Test
    void listAndCountSupportNullAndPopulatedStatusAndSearchFilters() {
        jdbc.update("TRUNCATE admin_audit, user_session, admin_bootstrap_metadata, user_account CASCADE");
        insert("approved-alice", "Alice", "爱丽丝", "APPROVED");
        insert("pending-bob", "Bob", "鲍勃", "PENDING");
        var mapper = new AdminUserMapper(dataSource());

        assertEquals(2, mapper.count(null, null));
        assertEquals(2, mapper.list(null, null, 0, 20).size());
        assertEquals(1, mapper.count("PENDING", null));
        assertEquals("pending-bob", mapper.list("PENDING", null, 0, 20).get(0).getAccount());
        assertEquals(1, mapper.count(null, "爱丽"));
        assertEquals("approved-alice", mapper.list(null, "ALICE", 0, 20).get(0).getAccount());
        assertEquals(0, mapper.count("REJECTED", "missing"));
    }

    private void insert(String account, String englishName, String chineseName, String status) {
        var id = UUID.randomUUID();
        jdbc.update("INSERT INTO user_account(id,account,normalized_account,password_hash,english_name,chinese_name,status) VALUES (?,?,?,?,?,?,?)",
            id, account, account, "test-hash", englishName, chineseName, status);
    }

    private static DriverManagerDataSource dataSource() {
        return new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }
}
