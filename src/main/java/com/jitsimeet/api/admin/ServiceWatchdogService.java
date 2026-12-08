package com.jitsimeet.api.admin;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 会议服务状态看门狗：定时探测配置的服务清单，状态落库；DOWN→UP 跳变计为一次重启。
 */
@Service
public class ServiceWatchdogService {

    private final JdbcTemplate jdbc;
    private final ServiceWatchdogProperties properties;

    public ServiceWatchdogService(JdbcTemplate jdbc, ServiceWatchdogProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /** 启动时为配置的服务预登记 UNKNOWN 行，保证接口能列出尚未探测的服务。 */
    @jakarta.annotation.PostConstruct
    public void init() {
        for (var target : properties.getServices()) {
            jdbc.update("INSERT INTO service_status(name, status) VALUES (?, 'UNKNOWN') ON CONFLICT (name) DO NOTHING", target.getName());
        }
    }

    @Scheduled(initialDelayString = "#{@serviceWatchdogProperties.intervalSeconds * 1000}",
        fixedDelayString = "#{@serviceWatchdogProperties.intervalSeconds * 1000}")
    public void probeAll() {
        for (var target : properties.getServices()) {
            probe(target);
        }
    }

    void probe(ServiceWatchdogProperties.ServiceTarget target) {
        String status = "DOWN";
        try {
            var client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(properties.getTimeoutMs())).build();
            var request = HttpRequest.newBuilder(URI.create(target.getUrl()))
                .timeout(Duration.ofMillis(properties.getTimeoutMs())).GET().build();
            int code = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            status = code >= 200 && code < 500 ? "UP" : "DOWN";
        } catch (Exception ignored) {
            status = "DOWN";
        }
        jdbc.update("""
            INSERT INTO service_status(name, status, last_check_at, restart_count, updated_at)
            VALUES (?, ?, now(), 0, now())
            ON CONFLICT (name) DO UPDATE SET
              restart_count = service_status.restart_count + CASE WHEN service_status.status = 'DOWN' AND EXCLUDED.status = 'UP' THEN 1 ELSE 0 END,
              status = EXCLUDED.status,
              last_check_at = EXCLUDED.last_check_at,
              updated_at = now()
            """, target.getName(), status);
    }
}
