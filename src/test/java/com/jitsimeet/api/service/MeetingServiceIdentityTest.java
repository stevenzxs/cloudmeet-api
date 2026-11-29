package com.jitsimeet.api.service;

import com.jitsimeet.api.auth.UserAccount;
import com.jitsimeet.api.dto.MeetingRequest;
import com.jitsimeet.api.mapper.MeetingBannerMapper;
import com.jitsimeet.api.mapper.MeetingMapper;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class MeetingServiceIdentityTest {
    private final MeetingMapper mapper = mock(MeetingMapper.class);
    private final MeetingService service = new MeetingService(mapper, mock(MeetingBannerMapper.class),
            mock(JitsiTokenService.class), mock(CreatorRecoveryService.class), mock(HostAuthorityFence.class));

    @Test
    void legacyCreateEntryPointCannotPersistCallerSuppliedIdentity() {
        assertThrows(IllegalStateException.class, () -> service.createInstant(request()));
        verifyNoInteractions(mapper);
    }

    @Test
    void legacyScheduleEntryPointCannotPersistCallerSuppliedIdentity() {
        assertThrows(IllegalStateException.class, () -> service.schedule(request()));
        verifyNoInteractions(mapper);
    }

    private MeetingRequest request() {
        return new MeetingRequest("123456789", "room", "", "spoofed", "host-key", "spoofed-id",
                null, java.time.Instant.now().plusSeconds(600), 30);
    }
}
