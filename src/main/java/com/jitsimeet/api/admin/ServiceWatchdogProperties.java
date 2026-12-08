package com.jitsimeet.api.admin;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 运维监控配置：被探测的会议服务清单与探测节奏。
 */
@ConfigurationProperties(prefix = "app.monitoring")
public class ServiceWatchdogProperties {

    /** 被探测服务清单（compose 内网地址）。 */
    private List<ServiceTarget> services = new ArrayList<>();
    /** 探测间隔（秒）。 */
    private int intervalSeconds = 30;
    /** 单次探测超时（毫秒）。 */
    private int timeoutMs = 3000;

    public List<ServiceTarget> getServices() { return services; }
    public void setServices(List<ServiceTarget> services) { this.services = services; }
    public int getIntervalSeconds() { return intervalSeconds; }
    public void setIntervalSeconds(int intervalSeconds) { this.intervalSeconds = intervalSeconds; }
    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }

    /** 单个被探测目标。 */
    public static class ServiceTarget {
        private String name;
        private String url;

        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
    }
}
