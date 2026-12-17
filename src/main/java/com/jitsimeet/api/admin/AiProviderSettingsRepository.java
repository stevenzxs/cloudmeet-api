package com.jitsimeet.api.admin;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Repository
public class AiProviderSettingsRepository {
    private final JdbcTemplate jdbc;
    private final AdminAuditMapper audit;
    public AiProviderSettingsRepository(JdbcTemplate jdbc, AdminAuditMapper audit) { this.jdbc = jdbc; this.audit = audit; }

    public Map<String, String> findProvider(String provider) {
        Map<String, String> result = new HashMap<>();
        jdbc.query("SELECT setting_key, setting_value FROM admin_ai_provider_setting WHERE provider = ?",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> result.put(rs.getString("setting_key"), rs.getString("setting_value")), provider);
        return result;
    }

    public boolean hasRunningMeeting() {
        Boolean running = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM meeting WHERE status = 'RUNNING')", Boolean.class);
        return Boolean.TRUE.equals(running);
    }

    public void lockMeetingTableForSettingsChange() {
        jdbc.execute("LOCK TABLE meeting IN SHARE MODE");
    }

    public void upsert(String provider, String key, String value, UUID actor) {
        jdbc.update("INSERT INTO admin_ai_provider_setting(provider,setting_key,setting_value,updated_by) VALUES (?,?,?,?) "
                + "ON CONFLICT(provider,setting_key) DO UPDATE SET setting_value=EXCLUDED.setting_value, updated_at=CURRENT_TIMESTAMP, updated_by=EXCLUDED.updated_by",
                provider, key, value, actor);
        audit.record(actor, null, "ai_settings.update", "{\"provider\":\"" + provider + "\",\"field\":\"" + key + "\"}");
    }
    public void clear(String provider, UUID actor) {
        audit.record(actor, null, "ai_settings.clear", "{\"provider\":\"" + provider + "\"}");
        jdbc.update("DELETE FROM admin_ai_provider_setting WHERE provider=?", provider);
    }
}
