package com.jitsimeet.api.transcript;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MinutesProviderConfiguration {
    @Bean
    DeepSeekMinutesClient deepSeekMinutesClient(
            @Value("${app.transcript.minutes.deepseek-enabled:false}") boolean enabled,
            @Value("${app.transcript.minutes.deepseek-api-key:}") String apiKey,
            @Value("${app.transcript.minutes.deepseek-endpoint:https://api.deepseek.com/chat/completions}") String endpoint,
            @Value("${app.transcript.minutes.deepseek-model:deepseek-chat}") String model) {
        return new DeepSeekMinutesClient(enabled, apiKey, endpoint, model);
    }
}
