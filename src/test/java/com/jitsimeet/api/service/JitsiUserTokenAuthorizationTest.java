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

    @Test
    void hostCredentialCanElevateNonOwnerButCannotChangeTokenIdentity() {
        JitsiTokenService service = service();
        UUID id = UUID.randomUUID();
        UserAccount user = user(id, "Trusted Name");
        Meeting meeting = meeting(UUID.randomUUID().toString());
        var response = service.issueHostToken(meeting, user, JitsiTokenService.HostCredentialEvidence.validatedFor(meeting.getRoomName()));
        String payload = payload(response.token());
        assertTrue(payload.contains("\"id\":\"" + id + "\""));
        assertTrue(payload.contains("\"moderator\":true"));
        assertTrue(payload.contains("\"affiliation\":\"owner\""));
    }

    @Test
    void ownerIsModeratorWithoutCredentialAndNonOwnerIsParticipantWithoutCredential() {
        JitsiTokenService service = service();
        UUID id = UUID.randomUUID();
        UserAccount owner = user(id, "Owner");
        Meeting ownedMeeting = meeting(id.toString());
        assertTrue(payload(service.issueHostToken(ownedMeeting, owner, null).token()).contains("\"moderator\":true"));
        UserAccount participant = user(UUID.randomUUID(), "Participant");
        assertTrue(payload(service.issueHostToken(ownedMeeting, participant, null).token()).contains("\"moderator\":false"));
    }

    @Test
    void credentialEvidenceForDifferentRoomDoesNotGrantModerator() {
        var service = service();
        var participant = user(UUID.randomUUID(), "Participant");
        var meeting = meeting(UUID.randomUUID().toString());
        String payload = payload(service.issueHostToken(meeting, participant,
                JitsiTokenService.HostCredentialEvidence.validatedFor("different-room")).token());
        assertTrue(payload.contains("\"moderator\":false"));
        assertTrue(payload.contains("\"affiliation\":\"member\""));
    }

    private JitsiTokenService service() {
        JitsiTokenProperties properties = new JitsiTokenProperties();
        properties.setAppId("app"); properties.setAppSecret("secret"); properties.setDomain("meet.example"); properties.setTtlHours(1);
        return new JitsiTokenService(properties);
    }
    private UserAccount user(UUID id, String name) {
        UserAccount user = new UserAccount(); user.setId(id); user.setEnglishName(name); user.setRole(UserRole.USER); return user;
    }
    private Meeting meeting(String creator) {
        return new Meeting("123456789", "Room", "", "Owner", "key", creator,
                Instant.now(), Instant.now().plusSeconds(3600), Meeting.STATUS_RUNNING);
    }
    private String payload(String token) { return new String(Base64.getUrlDecoder().decode(token.split("\\.")[1])); }
}
