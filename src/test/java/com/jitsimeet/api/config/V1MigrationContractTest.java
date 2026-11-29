package com.jitsimeet.api.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class V1MigrationContractTest {
    @Test
    void meetingKeepsCreatorIdentityAndAddsExplicitLegacyOwnershipProvenance() throws IOException {
        try (var migration = getClass().getResourceAsStream("/db/migration/V1__cloudmeet_postgresql_schema.sql")) {
            String sql = new String(migration.readAllBytes(), StandardCharsets.UTF_8);
            String meetingTable = sql.substring(sql.indexOf("CREATE TABLE meeting ("), sql.indexOf("CREATE UNIQUE INDEX uk_meeting_room_name"));

            assertTrue(meetingTable.matches("(?s).*creator_id\\s+TEXT,.*"), "creator_id keeps its existing identity semantics");
            assertTrue(meetingTable.matches("(?s).*ownership_source\\s+TEXT NOT NULL DEFAULT 'NATIVE'.*"),
                "legacy ownership is distinguishable without claiming historical creator authorship");
        }
    }
}
