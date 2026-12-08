package com.jitsimeet.api.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

@Repository
public class AdminUserMapper {
    private final JdbcTemplate jdbc;
    public AdminUserMapper(DataSource source) { jdbc = new JdbcTemplate(source); }
    public int updateStatus(UUID id, UserStatus status, UUID actor) {
        if (status == UserStatus.DISABLED) {
            jdbc.execute("SELECT pg_advisory_xact_lock(736281904)");
            Boolean isAdmin = jdbc.query("SELECT role='ADMIN' FROM user_account WHERE id=? FOR UPDATE",
                rs -> rs.next() ? rs.getBoolean(1) : null, id);
            if (Boolean.TRUE.equals(isAdmin) && jdbc.queryForObject(
                "SELECT count(*) FROM user_account WHERE role='ADMIN' AND status='APPROVED'", Integer.class) <= 1) return 0;
        }
        return switch (status) {
            case APPROVED -> jdbc.update("UPDATE user_account SET status='APPROVED', approved_by=?, approved_at=CURRENT_TIMESTAMP, rejected_by=NULL, rejected_at=NULL, disabled_by=NULL, disabled_at=NULL, updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'", actor, id);
            case REJECTED -> jdbc.update("UPDATE user_account SET status='REJECTED', rejected_by=?, rejected_at=CURRENT_TIMESTAMP, updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'", actor, id);
            case DISABLED -> jdbc.update("UPDATE user_account SET status='DISABLED', disabled_by=?, disabled_at=CURRENT_TIMESTAMP, updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='APPROVED'", actor, id);
            case PENDING -> 0;
        };
    }
    public int enable(UUID id, UUID actor) { return jdbc.update("UPDATE user_account SET status='APPROVED', disabled_by=NULL, disabled_at=NULL, updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='DISABLED'", id); }
    public List<UserAccount> list(String status, String query, int page, int size) {
        var sql = "SELECT * FROM user_account WHERE (?::varchar IS NULL OR status=?) AND (?::varchar IS NULL OR account ILIKE '%' || ? || '%' OR english_name ILIKE '%' || ? || '%' OR chinese_name ILIKE '%' || ? || '%') ORDER BY created_at DESC LIMIT ? OFFSET ?";
        return jdbc.query(sql, (rs, n) -> {
            var u = new UserAccount(); u.setId(rs.getObject("id", UUID.class)); u.setAccount(rs.getString("account"));
            u.setEnglishName(rs.getString("english_name")); u.setChineseName(rs.getString("chinese_name"));
            u.setStatus(UserStatus.valueOf(rs.getString("status"))); u.setRole(UserRole.valueOf(rs.getString("role")));
            u.setCreatedAt(rs.getTimestamp("created_at").toInstant()); return u;
        }, status, status, query, query, query, query, size, page * size);
    }
    public long count(String status, String query) {
        return jdbc.queryForObject("SELECT count(*) FROM user_account WHERE (?::varchar IS NULL OR status=?) AND (?::varchar IS NULL OR account ILIKE '%' || ? || '%' OR english_name ILIKE '%' || ? || '%' OR chinese_name ILIKE '%' || ? || '%')", Long.class, status,status,query,query,query,query);
    }
    public boolean hasAdmin() { return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_account WHERE role='ADMIN')", Boolean.class); }
    public int deleteById(UUID id) { return jdbc.update("DELETE FROM user_account WHERE id=?", id); }
    public int countOtherAdmins(UUID id) { return jdbc.queryForObject("SELECT count(*) FROM user_account WHERE role='ADMIN' AND id<>?", Integer.class, id); }
    public boolean markBootstrap(UUID id) { return jdbc.update("INSERT INTO admin_bootstrap_metadata(id, admin_user_id) VALUES (1, ?) ON CONFLICT (id) DO NOTHING", id) == 1; }
    public void lockBootstrap() { jdbc.execute("SELECT pg_advisory_xact_lock(736281904)"); }
}
