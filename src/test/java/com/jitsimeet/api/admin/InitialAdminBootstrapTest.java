package com.jitsimeet.api.admin;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InitialAdminBootstrapTest {
 @Test void noOpWhenAdminAlreadyExistsWithoutTouchingCredentials() {
  var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
  org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.Mockito.anyString(),org.mockito.Mockito.eq(Boolean.class))).thenReturn(true);
  var service=new AdminUserService(null,null,null,null,null,jdbc);
  assertFalse(service.initializeBootstrap("","","Administrator","管理员",true));
 }
 @Test void productionFailsClosedWhenAdminMissingAndCredentialMissing() {
  var jdbc=org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
  org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.Mockito.anyString(),org.mockito.Mockito.eq(Boolean.class))).thenReturn(false);
  var service=new AdminUserService(null,null,null,null,null,jdbc);
  var ex=assertThrows(IllegalStateException.class,()->service.initializeBootstrap("","","Administrator","管理员",true));
  assertEquals("Initial administrator bootstrap credentials are required in production",ex.getMessage());
 }
}
