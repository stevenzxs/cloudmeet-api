package com.jitsimeet.api.admin;

import com.jitsimeet.api.auth.*;
import com.jitsimeet.api.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AdminUserDeleteTest {

    private static AdminUserService newService(UserService users, UserMapper userMapper, AdminUserMapper adminMapper,
                                               SessionRepository sessions, AdminAuditMapper audit, JdbcTemplate jdbc) {
        return new AdminUserService(users, userMapper, adminMapper, sessions, audit, jdbc);
    }

    @Test
    void deleteUserRemovesSessionsAndWritesAudit() {
        var users = Mockito.mock(UserService.class); var userMapper = Mockito.mock(UserMapper.class);
        var adminMapper = Mockito.mock(AdminUserMapper.class); var sessions = Mockito.mock(SessionRepository.class);
        var audit = Mockito.mock(AdminAuditMapper.class); var jdbc = Mockito.mock(JdbcTemplate.class);
        var service = newService(users, userMapper, adminMapper, sessions, audit, jdbc);
        var actor = UUID.randomUUID(); var target = UUID.randomUUID();
        var user = new UserAccount(); user.setId(target); user.setRole(UserRole.USER); user.setAccount("plain.user");
        Mockito.when(userMapper.findById(target)).thenReturn(Optional.of(user));
        Mockito.when(adminMapper.deleteById(target)).thenReturn(1);

        service.delete(actor, target);

        var order = Mockito.inOrder(jdbc, adminMapper, audit);
        order.verify(audit).record(Mockito.eq(actor), Mockito.eq(target), Mockito.eq("USER_DELETED"), Mockito.contains("plain.user"));
        order.verify(jdbc).update("DELETE FROM user_session WHERE user_id=?", target);
        order.verify(adminMapper).deleteById(target);
    }

    @Test
    void deletingSelfIsRejected() {
        var service = newService(Mockito.mock(UserService.class), Mockito.mock(UserMapper.class),
            Mockito.mock(AdminUserMapper.class), Mockito.mock(SessionRepository.class), Mockito.mock(AdminAuditMapper.class),
            Mockito.mock(JdbcTemplate.class));
        var self = UUID.randomUUID();
        var ex = assertThrows(ApiException.class, () -> service.delete(self, self));
        assertEquals(40904, ex.getCode());
    }

    @Test
    void deletingLastAdminIsRejected() {
        var users = Mockito.mock(UserService.class); var userMapper = Mockito.mock(UserMapper.class);
        var adminMapper = Mockito.mock(AdminUserMapper.class);
        var service = newService(users, userMapper, adminMapper, Mockito.mock(SessionRepository.class),
            Mockito.mock(AdminAuditMapper.class), Mockito.mock(JdbcTemplate.class));
        var actor = UUID.randomUUID(); var target = UUID.randomUUID();
        var admin = new UserAccount(); admin.setId(target); admin.setRole(UserRole.ADMIN);
        Mockito.when(userMapper.findById(target)).thenReturn(Optional.of(admin));
        Mockito.when(adminMapper.countOtherAdmins(target)).thenReturn(0);

        var ex = assertThrows(ApiException.class, () -> service.delete(actor, target));
        assertEquals(40905, ex.getCode());
        Mockito.verify(adminMapper, Mockito.never()).deleteById(Mockito.any());
    }

    @Test
    void deletingUnknownUserIsRejected() {
        var userMapper = Mockito.mock(UserMapper.class);
        var service = newService(Mockito.mock(UserService.class), userMapper, Mockito.mock(AdminUserMapper.class),
            Mockito.mock(SessionRepository.class), Mockito.mock(AdminAuditMapper.class), Mockito.mock(JdbcTemplate.class));
        var target = UUID.randomUUID();
        Mockito.when(userMapper.findById(target)).thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> service.delete(UUID.randomUUID(), target));
    }
}
