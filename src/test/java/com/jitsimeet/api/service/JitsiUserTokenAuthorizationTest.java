package com.jitsimeet.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jitsimeet.api.auth.UserAccount;
import com.jitsimeet.api.config.JitsiTokenProperties;
import com.jitsimeet.api.domain.Meeting;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JitsiUserTokenAuthorizationTest {
    @Test
    void hostJwtIdentityIsCanonicalAndIndependentOfAuthenticatedAccountUuid() throws Exception {
        JitsiTokenProperties properties = new JitsiTokenProperties();
        properties.setAppId("app"); properties.setAppSecret("secret"); properties.setDomain("meet.example"); properties.setTtlHours(1);
        JitsiTokenService service = new JitsiTokenService(properties);
        UUID accountId = UUID.randomUUID();
        UserAccount user = new UserAccount(); user.setId(accountId); user.setEnglishName("Trusted Name");
        Meeting meeting = new Meeting("123456789", "Room", "", "Owner", "key", UUID.randomUUID().toString(),
                Instant.now(), Instant.now().plusSeconds(3600), Meeting.STATUS_RUNNING);

        String token = service.issueHostToken(meeting, user.getEnglishName()).token();
        JsonNode userClaims = new ObjectMapper().readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]))
                .path("context").path("user");
        String identity = userClaims.path("id").asText();

        assertTrue(identity.matches("host-v1-[A-Za-z0-9_-]{43}"));
        assertNotEquals(accountId.toString(), identity);
        assertEquals("Trusted Name", userClaims.path("name").asText());
        assertTrue(userClaims.path("moderator").asBoolean());
        assertEquals("owner", userClaims.path("affiliation").asText());
    }

    @Test
    void canonicalHostIdentityChangesWhenHostCredentialRotates() {
        JitsiTokenService service = service();
        Meeting original = meeting("host-key-original");
        Meeting rotated = meeting("host-key-rotated");

        assertNotEquals(service.hostIdentity(original), service.hostIdentity(rotated));
    }

    private JitsiTokenService service() {
        JitsiTokenProperties properties = new JitsiTokenProperties();
        properties.setAppId("app"); properties.setAppSecret("secret"); properties.setDomain("meet.example"); properties.setTtlHours(1);
        return new JitsiTokenService(properties);
    }

    private Meeting meeting(String hostKey) {
        return new Meeting("123456789", "Room", "", "Owner", hostKey, UUID.randomUUID().toString(),
                Instant.now(), Instant.now().plusSeconds(3600), Meeting.STATUS_RUNNING);
    }
}
