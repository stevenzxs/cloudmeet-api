package com.jitsimeet.api.transcript;

import com.jitsimeet.api.admin.AiProviderSettingsService;

/** Delegates each minutes operation to the currently configured service plan. */
final class DynamicMinutesProvider implements MinutesProvider {
    private final BailianMinutesClient bailian;
    private final IndependentAiClient meetingManagement;
    private final AiProviderSettingsService settings;
    private final String defaultPlan;

    DynamicMinutesProvider(BailianMinutesClient bailian, IndependentAiClient meetingManagement,
                           AiProviderSettingsService settings, String defaultPlan) {
        this.bailian = bailian;
        this.meetingManagement = meetingManagement;
        this.settings = settings;
        this.defaultPlan = defaultPlan;
    }

    private MinutesProvider selected() {
        String plan = settings.getEffectiveServicePlan().plan();
        if (plan == null || plan.isBlank()) plan = defaultPlan;
        return switch (MeetingMinutesPlan.parse(plan)) {
            case BAILIAN -> bailian;
            case MEETING_MANAGEMENT -> meetingManagement;
        };
    }

    @Override public String summarize(String transcript, String currentMinutes) { return selected().summarize(transcript, currentMinutes); }
    @Override public FinalMinutes generateFinal(String transcript, String meetingId) { return selected().generateFinal(transcript, meetingId); }
    @Override public boolean isAvailable() { return selected().isAvailable(); }
    @Override public void setMeetingId(String meetingId) { selected().setMeetingId(meetingId); }
}
