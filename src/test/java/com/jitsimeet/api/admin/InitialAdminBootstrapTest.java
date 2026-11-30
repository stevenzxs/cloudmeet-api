package com.jitsimeet.api.admin;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InitialAdminBootstrapTest {
  @Test void failsWhenBootstrapIsEnabledButCredentialsAreInvalid() {
   var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
   org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.Mockito.anyString(),org.mockito.Mockito.eq(Boolean.class))).thenReturn(false);
   var users=org.mockito.Mockito.mock(com.jitsimeet.api.auth.UserService.class);
   var service=new AdminUserService(users,null,null,null,null,jdbc);
   for (var input : new String[][]{
       {"", "A-strong-password-123", "Administrator", "管理员"},
       {"admin", "", "Administrator", "管理员"},
       {"bad account", "A-strong-password-123", "Administrator", "管理员"},
       {"admin", "A-strong-password-123", " ", "管理员"},
       {"admin", "密".repeat(25), "Administrator", "管理员"}
   }) {
    assertThrows(IllegalStateException.class,
      () -> service.initializeBootstrap(input[0],input[1],input[2],input[3],true));
   }
   org.mockito.Mockito.verify(users,org.mockito.Mockito.never()).createInitialAdmin(
     org.mockito.Mockito.anyString(),org.mockito.Mockito.anyString(),org.mockito.Mockito.anyString(),org.mockito.Mockito.anyString());
  }

 @Test void noOpWhenAdminAlreadyExistsWithoutTouchingCredentials() {
  var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
  org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.Mockito.anyString(),org.mockito.Mockito.eq(Boolean.class))).thenReturn(true);
  var service=new AdminUserService(null,null,null,null,null,jdbc);
  assertFalse(service.initializeBootstrap("","","Administrator","管理员",true));
 }
  @Test void skipsBootstrapOutsideProductionWhenCredentialsAreMissing() {
  var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
  org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.Mockito.anyString(),org.mockito.Mockito.eq(Boolean.class))).thenReturn(false);
  var service=new AdminUserService(null,null,null,null,null,jdbc);
    assertFalse(service.initializeBootstrap("","","Administrator","管理员",false));
  }
  @Test void productionErrorDoesNotExposeBootstrapCredentialValues() {
   var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
   org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.Mockito.anyString(),org.mockito.Mockito.eq(Boolean.class))).thenReturn(false);
   var users=org.mockito.Mockito.mock(com.jitsimeet.api.auth.UserService.class);
   var service=new AdminUserService(users,null,null,null,null,jdbc);
    var ex=assertThrows(IllegalStateException.class,()->service.initializeBootstrap("bad account","secret-value","Admin","管理员",true));
   assertEquals("Initial administrator bootstrap credentials are required in production",ex.getMessage());
  }
}
