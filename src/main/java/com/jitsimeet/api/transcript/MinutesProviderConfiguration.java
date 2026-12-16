package com.jitsimeet.api.transcript;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MinutesProviderConfiguration {
    @Bean
    MinutesProvider selectedMinutesProvider(
            @Value("${app.transcript.minutes.service-plan:BAILIAN}") String servicePlan,
            BailianMinutesClient bailian, IndependentAiClient independent) {
        return switch (MeetingMinutesPlan.parse(servicePlan)) {
            case BAILIAN -> bailian;
            case MEETING_MANAGEMENT -> independent;
        };
    }

    @Bean
    @org.springframework.context.annotation.Primary
    BailianMinutesClient bailianMinutesClient(
            @Value("${app.transcript.minutes.bailian-enabled:false}") boolean enabled,
            @Value("${app.transcript.minutes.bailian-api-key:}") String apiKey,
            @Value("${app.transcript.minutes.bailian-endpoint:https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions}") String endpoint,
            @Value("${app.transcript.minutes.bailian-model:qwen3.7-flash}") String model,
            com.jitsimeet.api.admin.AiProviderSettingsService settings) {
        return new BailianMinutesClient(() -> {
            return settings.getEffectiveMinutes(enabled, apiKey, endpoint, model);
        });
    }

}
