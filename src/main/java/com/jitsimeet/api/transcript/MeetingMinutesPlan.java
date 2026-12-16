package com.jitsimeet.api.transcript;

import java.util.Locale;

public enum MeetingMinutesPlan {
    BAILIAN, MEETING_MANAGEMENT;

    public static MeetingMinutesPlan parse(String value) {
        if (value == null || value.isBlank()) return BAILIAN;
        try { return valueOf(value.trim().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException error) { throw new IllegalStateException("Unsupported meeting minutes service plan"); }
    }
}
