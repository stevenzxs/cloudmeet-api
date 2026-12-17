package com.jitsimeet.api.service;

import com.jitsimeet.api.transcript.MeetingMinutesFinalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

@Service
public class MeetingRunningRecoveryService {
    private static final Logger log = LoggerFactory.getLogger(MeetingRunningRecoveryService.class);
    private static final int BATCH_SIZE = 100;
    private static final Duration MAX_TIMEOUT = Duration.ofHours(24);
    private final MeetingRunningRecoveryClaimService claimService;
    private final MeetingMinutesFinalizer minutesFinalizer;
    private final Duration timeout;

    @Autowired
    public MeetingRunningRecoveryService(MeetingRunningRecoveryClaimService claimService, MeetingMinutesFinalizer minutesFinalizer,
            @Value("${app.meeting.recovery.timeout-ms:86400000}") long timeoutMillis) {
        this.claimService = claimService;
        this.minutesFinalizer = minutesFinalizer;
        if (timeoutMillis <= 0) throw new IllegalArgumentException("Meeting recovery timeout must be positive");
        this.timeout = Duration.ofMillis(Math.min(timeoutMillis, MAX_TIMEOUT.toMillis()));
    }

    @Scheduled(fixedDelayString = "${app.meeting.recovery.interval-ms:300000}")
    public void recoverTimedOutMeetings() {
        var recovered = claimService.claimTimedOut(Instant.now().minus(timeout), BATCH_SIZE);
        if (recovered.isEmpty()) return;
        log.info("Recovered {} meetings at or beyond the {}-millisecond timeout",
                recovered.size(), timeout.toMillis());
        for (var meeting : recovered) {
            try {
                minutesFinalizer.finalizeMeeting(meeting.id());
            } catch (Exception error) {
                log.warn("Finalizing minutes for recovered meeting {} failed ({})",
                        meeting.id(), error.getClass().getSimpleName());
            }
        }
    }
}
