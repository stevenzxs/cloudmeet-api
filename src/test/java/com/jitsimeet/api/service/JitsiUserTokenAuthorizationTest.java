package com.jitsimeet.api.service;

import com.jitsimeet.api.auth.UserAccount;
import com.jitsimeet.api.auth.UserRole;
import com.jitsimeet.api.config.JitsiTokenProperties;
import com.jitsimeet.api.domain.Meeting;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JitsiUserTokenAuthorizationTest {
    @Test
    void bindsParticipantClaimsToApprovedAccountRatherThanRequestIdentity() {
        JitsiTokenProperties properties = new JitsiTokenProperties();
        properties.setAppId("app"); properties.setAppSecret("secret"); properties.setDomain("meet.example"); properties.setTtlHours(1);
        JitsiTokenService service = new JitsiTokenService(properties);
        UUID id = UUID.randomUUID();
        UserAccount user = new UserAccount(); user.setId(id); user.setEnglishName("Trusted Name"); user.setRole(UserRole.USER);
        Meeting meeting = new Meeting("123456789", "Room", "", "Owner", "key", UUID.randomUUID().toString(),
                Instant.now(), Instant.now().plusSeconds(3600), Meeting.STATUS_RUNNING);
        String payload = new String(Base64.getUrlDecoder().decode(service.issueHostToken(meeting, user).token().split("\\.")[1]));
        assertTrue(payload.contains("\"id\":\"" + id + "\""));
        assertTrue(payload.contains("\"name\":\"Trusted Name\""));
        assertTrue(payload.contains("\"moderator\":false"));
        assertTrue(payload.contains("\"affiliation\":\"member\""));
    }
}
