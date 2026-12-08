package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.AdminSystemMetricsResponse;
import com.jitsimeet.api.auth.dto.UserProfileResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理后台运维监控接口。
 */
@RestController
@RequestMapping("/admin/system")
public class AdminSystemController {

    private final SystemMetricsService metrics;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public AdminSystemController(SystemMetricsService metrics, org.springframework.jdbc.core.JdbcTemplate jdbc) { this.metrics = metrics; this.jdbc = jdbc; }

    @GetMapping("/metrics")
    public AdminSystemMetricsResponse metrics() { requireAdmin(); return metrics.sample(); }

    @GetMapping("/services")
    public com.jitsimeet.api.admin.dto.AdminServicesResponse services() {
        requireAdmin();
        var rows = jdbc.query("SELECT name, status, last_check_at, restart_count FROM service_status ORDER BY name",
            (rs, n) -> new com.jitsimeet.api.admin.dto.AdminServicesResponse.Entry(
                rs.getString("name"), rs.getString("status"),
                rs.getTimestamp("last_check_at") == null ? null : rs.getTimestamp("last_check_at").toInstant(),
                rs.getLong("restart_count")));
        return new com.jitsimeet.api.admin.dto.AdminServicesResponse(rows);
    }

    static void requireAdmin() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserProfileResponse profile)
            || profile.role() != com.jitsimeet.api.auth.UserRole.ADMIN) throw new AccessDeniedException("Administrator role required");
    }
}
