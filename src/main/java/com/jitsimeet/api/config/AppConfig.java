package com.jitsimeet.api.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 应用基础配置，启用服务端 JWT 签发所需的配置绑定。
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties({JitsiTokenProperties.class, com.jitsimeet.api.admin.ServiceWatchdogProperties.class,
        com.jitsimeet.api.admin.AiProviderSettingsProperties.class})
public class AppConfig {
}
