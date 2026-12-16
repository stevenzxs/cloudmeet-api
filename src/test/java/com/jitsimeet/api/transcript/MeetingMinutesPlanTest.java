package com.jitsimeet.api.transcript;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MeetingMinutesPlanTest {
    @Test void defaultsToBailian() { assertEquals(MeetingMinutesPlan.BAILIAN, MeetingMinutesPlan.parse(null)); }
    @Test void selectsCompleteMeetingManagementPlan() { assertEquals(MeetingMinutesPlan.MEETING_MANAGEMENT, MeetingMinutesPlan.parse("MEETING_MANAGEMENT")); }
    @Test void rejectsUnknownPlan() { assertThrows(IllegalStateException.class, () -> MeetingMinutesPlan.parse("OTHER")); }
}
