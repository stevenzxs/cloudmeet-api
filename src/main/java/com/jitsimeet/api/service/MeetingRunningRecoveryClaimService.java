package com.jitsimeet.api.service;

import com.jitsimeet.api.mapper.MeetingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class MeetingRunningRecoveryClaimService {
    private final MeetingMapper meetingMapper;

    public MeetingRunningRecoveryClaimService(MeetingMapper meetingMapper) {
        this.meetingMapper = meetingMapper;
    }

    @Transactional
    public List<MeetingMapper.RecoveredMeeting> claimTimedOut(Instant cutoff, int batchSize) {
        return meetingMapper.recoverTimedOut(cutoff, batchSize);
    }
}
