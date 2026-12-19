package com.jitsimeet.api.transcript;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record TranscriptIngestRequest(
        @NotBlank @Pattern(regexp = "\\d{9}") String roomName,
        @NotBlank @Size(max = 128) String meetingInstanceId,
        @NotBlank @Size(max = 128) String segmentId,
        @NotNull Instant timestamp,
        @NotBlank @Size(max = 20_000) String text,
        @Size(max = 256) String speakerId,
        @Size(max = 256) String speakerName) {
    public TranscriptIngestRequest(String roomName, String meetingInstanceId, String segmentId,
                                   Instant timestamp, String text, String speakerId) {
        this(roomName, meetingInstanceId, segmentId, timestamp, text, speakerId, null);
    }
}
