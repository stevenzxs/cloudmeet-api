package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.AdminStatsOverviewResponse;
import com.jitsimeet.api.auth.dto.UserProfileResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理后台 Dashboard 统计接口。
 */
@RestController
@RequestMapping("/admin/stats")
public class AdminStatsController {

    private final AdminStatsMapper stats;

    public AdminStatsController(AdminStatsMapper stats) { this.stats = stats; }

    @GetMapping("/overview")
    public AdminStatsOverviewResponse overview() { requireAdmin(); return stats.overview(); }

    private void requireAdmin() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof UserProfileResponse profile)
            || profile.role() != com.jitsimeet.api.auth.UserRole.ADMIN) throw new AccessDeniedException("Administrator role required");
    }
}
