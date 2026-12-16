package com.jitsimeet.api.transcript;

public interface MinutesProvider {
    String summarize(String transcript, String currentMinutes);
    FinalMinutes generateFinal(String transcript, String meetingId);
    boolean isAvailable();
    default void setMeetingId(String meetingId) { }
}
