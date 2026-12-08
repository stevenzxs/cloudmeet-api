package com.jitsimeet.api.admin;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import javax.sql.DataSource;
import java.util.UUID;
@Repository
public class AdminAuditMapper {
 private final JdbcTemplate jdbc;
 public AdminAuditMapper(DataSource source) { jdbc=new JdbcTemplate(source); }
 public void record(UUID actor, UUID target, String action) { jdbc.update("INSERT INTO admin_audit(id,actor_user_id,target_user_id,action,details) VALUES (?,?,?,?,'{}'::jsonb)",UUID.randomUUID(),actor,target,action); }
  public void record(UUID actor, UUID target, String action, String detailsJson) { jdbc.update("INSERT INTO admin_audit(id,actor_user_id,target_user_id,action,details) VALUES (?,?,?,?,?::jsonb)",UUID.randomUUID(),actor,target,action,detailsJson); }
}
