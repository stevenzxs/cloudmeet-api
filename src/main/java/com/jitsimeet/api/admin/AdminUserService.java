package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.*;
import com.jitsimeet.api.auth.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.security.SecureRandom;
import java.util.UUID;

@Service
public class AdminUserService {
 private static final SecureRandom RANDOM=new SecureRandom();
 private final UserService users; private final UserMapper userMapper; private final AdminUserMapper adminMapper; private final SessionRepository sessions; private final AdminAuditMapper audit;
 private final org.springframework.jdbc.core.JdbcTemplate jdbc;
  @org.springframework.beans.factory.annotation.Autowired
  public AdminUserService(UserService users, UserMapper userMapper, AdminUserMapper adminMapper, SessionRepository sessions, AdminAuditMapper audit, javax.sql.DataSource dataSource) { this.users=users; this.userMapper=userMapper; this.adminMapper=adminMapper; this.sessions=sessions; this.audit=audit; this.jdbc=new org.springframework.jdbc.core.JdbcTemplate(dataSource); }
 AdminUserService(UserService users, UserMapper userMapper, AdminUserMapper adminMapper, SessionRepository sessions, AdminAuditMapper audit, org.springframework.jdbc.core.JdbcTemplate jdbc) { this.users=users; this.userMapper=userMapper; this.adminMapper=adminMapper; this.sessions=sessions; this.audit=audit; this.jdbc=jdbc; }
 public AdminUserPageResponse list(String status,String q,int page,int size) {
  if(page<0 || size<1 || size>100) throw new IllegalArgumentException("Invalid pagination");
  String s=status==null||status.isBlank()?null:UserStatus.valueOf(status).name(); String query=q==null||q.isBlank()?null:q.trim();
  var rows=adminMapper.list(s,query,page,size).stream().map(AdminUserResponse::from).toList(); return new AdminUserPageResponse(rows,adminMapper.count(s,query),page,size);
 }
  @Transactional public boolean initializeBootstrap(String account,String password,String englishName,String chineseName,boolean production) {
    jdbc.execute("SELECT pg_advisory_xact_lock(736281904)");
    if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_account WHERE role='ADMIN')",Boolean.class))) return false;
    if(!validBootstrapCredentials(account,password,englishName,chineseName)) {
     if(production) throw new IllegalStateException("Initial administrator bootstrap credentials are required in production");
     return false;
    }
   var admin=users.createInitialAdmin(account,englishName,chineseName,password);
   jdbc.update("INSERT INTO admin_bootstrap_metadata(id,admin_user_id) VALUES (1,?) ON CONFLICT (id) DO NOTHING",admin.getId());
   return true;
  }
  private static boolean validBootstrapCredentials(String account,String password,String englishName,String chineseName) {
   if(account==null||password==null||englishName==null||chineseName==null) return false;
   account=account.trim(); englishName=englishName.trim(); chineseName=chineseName.trim();
   return !account.isEmpty()&&account.length()<=AuthProperties.ACCOUNT_MAX_LENGTH&&account.matches(AuthProperties.ACCOUNT_PATTERN)
      &&password.length()>=8&&password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=AuthProperties.PASSWORD_MAX_LENGTH
     &&!englishName.isEmpty()&&englishName.length()<=AuthProperties.NAME_MAX_LENGTH
     &&!chineseName.isEmpty()&&chineseName.length()<=AuthProperties.NAME_MAX_LENGTH;
  }
 @Transactional public AdminUserResponse create(UUID actor,AdminCreateUserRequest request) {
  var password=generateInitialPassword();
  var user=users.createAdminUser(request.account(),request.englishName(),request.chineseName(),password);
  audit.record(actor,user.getId(),"USER_CREATED"); var response=AdminUserResponse.from(user);
  return new AdminUserResponse(response.id(),response.account(),response.englishName(),response.chineseName(),response.status(),response.role(),response.createdAt(),true,password);
 }
 @Transactional public void approve(UUID actor,UUID id) { change(actor,id,UserStatus.APPROVED,"USER_APPROVED",true); }
 @Transactional public void reject(UUID actor,UUID id) { change(actor,id,UserStatus.REJECTED,"USER_REJECTED",false); }
 @Transactional public void disable(UUID actor,UUID id) { change(actor,id,UserStatus.DISABLED,"USER_DISABLED",true); }
  @Transactional public void enable(UUID actor,UUID id) {
  if(userMapper.findById(id).filter(u->u.getStatus()==UserStatus.DISABLED).isEmpty()) throw new IllegalStateException("User cannot be enabled");
   if(adminMapper.enable(id,actor)!=1) throw new IllegalStateException("User status changed concurrently"); audit.record(actor,id,"USER_ENABLED");
  }
  @Transactional public String resetPassword(UUID actor, UUID id) {
   if (userMapper.findById(id).isEmpty()) throw new IllegalArgumentException("User not found");
   var password=generateInitialPassword();
   users.setAdminPassword(id,password); audit.record(actor,id,"USER_PASSWORD_RESET"); return password;
  }
  @Transactional public void setPassword(UUID actor, UUID id, String password) {
   users.setAdminPassword(id,password); audit.record(actor,id,"USER_PASSWORD_CHANGED");
  }
 @Transactional public void delete(UUID actor, UUID id) {
    if (actor.equals(id)) throw new com.jitsimeet.api.exception.ApiException(com.jitsimeet.api.exception.ApiErrorCode.USER_DELETE_SELF);
    var target = userMapper.findById(id).orElseThrow(() -> new IllegalArgumentException("User not found"));
    if (target.getRole() == UserRole.ADMIN) {
     adminMapper.lockBootstrap();
     if (adminMapper.countOtherAdmins(id) <= 0) throw new com.jitsimeet.api.exception.ApiException(com.jitsimeet.api.exception.ApiErrorCode.USER_LAST_ADMIN);
    }
    audit.record(actor, id, "USER_DELETED", "{\"account\":\"" + target.getAccount() + "\",\"userId\":\"" + id + "\"}");
    jdbc.update("DELETE FROM user_session WHERE user_id=?", id);
    if (adminMapper.deleteById(id) != 1) throw new IllegalStateException("User deleted concurrently");
   }
  private void change(UUID actor,UUID id,UserStatus status,String action,boolean revoke) {
  if(userMapper.findById(id).isEmpty()) throw new IllegalArgumentException("User not found");
  if(adminMapper.updateStatus(id,status,actor)!=1) throw new IllegalStateException("User cannot transition to requested status");
  if(revoke) sessions.revokeAllForUser(id); audit.record(actor,id,action);
 }
 private static final String INITIAL_PASSWORD_CHARS="23456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz";
  static String generateInitialPassword() { StringBuilder sb=new StringBuilder(8); for(int i=0;i<8;i++) sb.append(INITIAL_PASSWORD_CHARS.charAt(RANDOM.nextInt(INITIAL_PASSWORD_CHARS.length()))); return sb.toString(); }
}
