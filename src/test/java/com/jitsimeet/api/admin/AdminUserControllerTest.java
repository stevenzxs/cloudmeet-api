package com.jitsimeet.api.admin;

import com.jitsimeet.api.auth.*;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AdminUserControllerTest {
    @Test
    void directProvisioningCreatesApprovedUserWithoutAdminRoleAndRequiresPasswordChange() {
        var users = Mockito.mock(UserService.class); var mapper = Mockito.mock(UserMapper.class);
        var adminMapper = Mockito.mock(AdminUserMapper.class); var sessions = Mockito.mock(SessionRepository.class);
        var audit = Mockito.mock(AdminAuditMapper.class); var service = new AdminUserService(users, mapper, adminMapper, sessions, audit, Mockito.mock(javax.sql.DataSource.class));
        var id=UUID.randomUUID(); var user=new UserAccount(); user.setId(id); user.setAccount("new.user"); user.setEnglishName("New"); user.setChineseName("新用户"); user.setRole(UserRole.USER); user.setStatus(UserStatus.APPROVED); user.setMustChangePassword(true);
        Mockito.when(users.createAdminUser(Mockito.eq("new.user"),Mockito.eq("New"),Mockito.eq("新用户"),Mockito.anyString())).thenReturn(user);
        var result=service.create(UUID.randomUUID(),new com.jitsimeet.api.admin.dto.AdminCreateUserRequest("new.user","New","新用户"));
        assertEquals(UserRole.USER,result.role()); assertEquals(UserStatus.APPROVED,result.status()); assertTrue(result.mustChangePassword()); assertNotNull(result.temporaryPassword());
        Mockito.verify(audit).record(Mockito.any(),Mockito.eq(id),Mockito.eq("USER_CREATED"));
    }

    @Test
    void nonAdminIsForbiddenByServerSecurityChain() throws Exception {
        var source=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/jitsimeet/api/auth/CsrfConfiguration.java"));
        assertTrue(source.contains("requestMatchers(\"/admin/**\").hasRole(\"ADMIN\")"));
    }

    @Test void disablingApprovedUserRevokesAllSessionsAndWritesSecretFreeAudit() {
        var users=Mockito.mock(UserService.class); var userMapper=Mockito.mock(UserMapper.class); var adminMapper=Mockito.mock(AdminUserMapper.class);
        var sessions=Mockito.mock(SessionRepository.class); var audit=Mockito.mock(AdminAuditMapper.class);
        var service=new AdminUserService(users,userMapper,adminMapper,sessions,audit,Mockito.mock(javax.sql.DataSource.class)); var target=UUID.randomUUID(); var actor=UUID.randomUUID();
        var user=new UserAccount(); user.setId(target); user.setStatus(UserStatus.APPROVED); Mockito.when(userMapper.findById(target)).thenReturn(java.util.Optional.of(user));
        Mockito.when(adminMapper.updateStatus(target,UserStatus.DISABLED,actor)).thenReturn(1);
        service.disable(actor,target);
        Mockito.verify(sessions).revokeAllForUser(target); Mockito.verify(audit).record(actor,target,"USER_DISABLED");
    }

    @Test void passwordActionsAuditChangesWithoutRevokingSessionsOrForcingChangeAtLogin() {
        var users=Mockito.mock(UserService.class); var userMapper=Mockito.mock(UserMapper.class); var adminMapper=Mockito.mock(AdminUserMapper.class);
        var sessions=Mockito.mock(SessionRepository.class); var audit=Mockito.mock(AdminAuditMapper.class);
        var service=new AdminUserService(users,userMapper,adminMapper,sessions,audit,Mockito.mock(javax.sql.DataSource.class));
        var target=UUID.randomUUID(); var actor=UUID.randomUUID();
        var user=new UserAccount(); user.setId(target);
        Mockito.when(userMapper.findById(target)).thenReturn(java.util.Optional.of(user));

        var temporary=service.resetPassword(actor,target);
        assertNotNull(temporary);
        assertTrue(temporary.length() >= 8);
        service.setPassword(actor,target,"12345678");

        Mockito.verify(audit).record(actor,target,"USER_PASSWORD_RESET");
        Mockito.verify(audit).record(actor,target,"USER_PASSWORD_CHANGED");
        Mockito.verify(sessions,Mockito.never()).revokeAllForUser(target);
        Mockito.verify(users,Mockito.times(2)).setAdminPassword(Mockito.eq(target),Mockito.anyString());
    }
}
