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

    public AdminSystemController(SystemMetricsService metrics) { this.metrics = metrics; }

    @GetMapping("/metrics")
    public AdminSystemMetricsResponse metrics() { requireAdmin(); return metrics.sample(); }

    static void requireAdmin() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserProfileResponse profile)
            || profile.role() != com.jitsimeet.api.auth.UserRole.ADMIN) throw new AccessDeniedException("Administrator role required");
    }
}
