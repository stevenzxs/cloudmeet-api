package com.jitsimeet.api.transcript;

import com.jitsimeet.api.domain.Meeting;
import com.jitsimeet.api.mapper.MeetingMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;

@Service
public class TranscriptIngestService {
    private final MeetingMapper meetings;
    private final JdbcTemplate jdbc;
    private final byte[] serviceToken;

    public TranscriptIngestService(MeetingMapper meetings, JdbcTemplate jdbc,
                                   @org.springframework.beans.factory.annotation.Value("${app.transcript.service-token:}") String serviceToken) {
        this.meetings = meetings;
        this.jdbc = jdbc;
        this.serviceToken = serviceToken == null ? new byte[0] : serviceToken.getBytes(StandardCharsets.UTF_8);
    }

    public IngestResult ingest(String providedToken, TranscriptIngestRequest request) {
        byte[] provided = providedToken == null ? new byte[0] : providedToken.getBytes(StandardCharsets.UTF_8);
        if (serviceToken.length == 0 || !MessageDigest.isEqual(serviceToken, provided)) {
            throw new TranscriptIngestException(HttpStatus.UNAUTHORIZED);
        }
        if (!valid(request)) throw new TranscriptIngestException(HttpStatus.BAD_REQUEST);

        Meeting meeting = meetings.findByRoomName(request.roomName())
                .orElseThrow(() -> new TranscriptIngestException(HttpStatus.NOT_FOUND));
        if (!Meeting.STATUS_RUNNING.equals(meeting.getStatus())
                || (meeting.getScheduledEndTime() != null && !meeting.getScheduledEndTime().isAfter(Instant.now()))) {
            throw new TranscriptIngestException(HttpStatus.CONFLICT);
        }

        jdbc.update("""
                INSERT INTO meeting_transcript_segment
                  (meeting_id, meeting_instance_id, segment_id, occurred_at, room_name, text_body, speaker_id, speaker_name, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (meeting_id, meeting_instance_id, segment_id) DO NOTHING
                """, meeting.getId(), request.meetingInstanceId(), request.segmentId(), Timestamp.from(request.timestamp()),
                request.roomName(), request.text(), request.speakerId(), request.speakerName(), Timestamp.from(Instant.now()));
        return new IngestResult(true);
    }

    private boolean valid(TranscriptIngestRequest request) {
        return request != null && request.roomName() != null && request.roomName().matches("\\d{9}")
                && request.meetingInstanceId() != null && !request.meetingInstanceId().isBlank()
                && request.meetingInstanceId().length() <= 128
                && request.segmentId() != null && !request.segmentId().isBlank() && request.segmentId().length() <= 128
                && request.timestamp() != null && request.text() != null && !request.text().isBlank()
                && request.text().length() <= 20_000
                && (request.speakerId() == null || request.speakerId().length() <= 256)
                && (request.speakerName() == null || request.speakerName().length() <= 256);
    }

    public record IngestResult(boolean accepted) { }
}
