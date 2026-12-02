package com.jitsimeet.api.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

@Repository
public class UserMapper {
    private final JdbcTemplate jdbc;
    private final RowMapper<UserAccount> rowMapper = this::map;

    public UserMapper(DataSource dataSource) { this.jdbc = new JdbcTemplate(dataSource); }

    public void insert(UserAccount user) {
        jdbc.update("INSERT INTO user_account(id, account, normalized_account, password_hash, english_name, chinese_name, status, role, must_change_password) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
            user.getId(), user.getAccount(), user.getNormalizedAccount(), user.getPasswordHash(), user.getEnglishName(),
            user.getChineseName(), user.getStatus().name(), user.getRole().name(), user.isMustChangePassword());
    }
    public Optional<UserAccount> findByNormalizedAccount(String normalizedAccount) {
        return jdbc.query("SELECT * FROM user_account WHERE normalized_account = ?", rowMapper, normalizedAccount).stream().findFirst();
    }
    public Optional<UserAccount> findById(java.util.UUID id) {
        return jdbc.query("SELECT * FROM user_account WHERE id = ?", rowMapper, id).stream().findFirst();
    }

    public int countByNormalizedAccount(String normalizedAccount) {
        return jdbc.queryForObject("SELECT count(*) FROM user_account WHERE normalized_account = ?", Integer.class, normalizedAccount);
    }

    public int updatePassword(java.util.UUID id, String passwordHash) {
        return jdbc.update("UPDATE user_account SET password_hash = ? WHERE id = ?", passwordHash, id);
    }

    public void promoteToAdmin(java.util.UUID id) { jdbc.update("UPDATE user_account SET role='ADMIN', status='APPROVED', must_change_password=TRUE WHERE id=?", id); }

    private UserAccount map(ResultSet rs, int row) throws SQLException {
        var user = new UserAccount();
        user.setId(rs.getObject("id", java.util.UUID.class)); user.setAccount(rs.getString("account"));
        user.setNormalizedAccount(rs.getString("normalized_account")); user.setPasswordHash(rs.getString("password_hash"));
        user.setEnglishName(rs.getString("english_name")); user.setChineseName(rs.getString("chinese_name"));
        user.setStatus(UserStatus.valueOf(rs.getString("status"))); user.setRole(UserRole.valueOf(rs.getString("role")));
        user.setMustChangePassword(rs.getBoolean("must_change_password"));
        user.setCreatedAt(rs.getTimestamp("created_at").toInstant()); user.setUpdatedAt(rs.getTimestamp("updated_at").toInstant());
        return user;
    }
}
