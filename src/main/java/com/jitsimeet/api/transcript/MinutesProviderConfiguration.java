package com.jitsimeet.api.transcript;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MinutesProviderConfiguration {
    @Bean
    @org.springframework.context.annotation.Primary
    MinutesProvider selectedMinutesProvider(BailianMinutesClient bailian, IndependentAiClient independent,
            com.jitsimeet.api.admin.AiProviderSettingsService settings,
            @Value("${app.transcript.minutes.service-plan:BAILIAN}") String defaultPlan) {
        return new DynamicMinutesProvider(bailian, independent, settings, defaultPlan);
    }

    @Bean
    BailianMinutesClient bailianMinutesClient(
            @Value("${app.transcript.minutes.bailian-enabled:true}") boolean enabled,
            @Value("${app.transcript.minutes.bailian-api-key:}") String apiKey,
            @Value("${app.transcript.minutes.bailian-endpoint:https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions}") String endpoint,
            @Value("${app.transcript.minutes.bailian-model:qwen3.7-flash}") String model,
            @Value("${app.transcript.minutes.request-timeout-seconds:120}") long timeoutSeconds,
            @Value("${app.transcript.minutes.enable-thinking:false}") boolean enableThinking,
            com.jitsimeet.api.admin.AiProviderSettingsService settings) {
        return new BailianMinutesClient(() -> {
            return settings.getEffectiveMinutes(enabled, apiKey, endpoint, model);
        }, java.time.Duration.ofSeconds(timeoutSeconds), enableThinking);
    }

}
