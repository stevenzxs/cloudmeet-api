package com.jitsimeet.api.admin.dto;

/**
 * 管理后台 Dashboard 统计概览。
 */
public record AdminStatsOverviewResponse(Group running, Group scheduled, Group ended, Users users) {

    /** 会议分组统计：数量与累计时长（秒）。 */
    public record Group(long count, long totalSeconds) {}

    /** 用户统计：总量与各状态数量。 */
    public record Users(long total, long approved, long pending, long disabled, long rejected) {}
}
