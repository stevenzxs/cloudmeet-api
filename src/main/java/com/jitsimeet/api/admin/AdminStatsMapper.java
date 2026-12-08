package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.AdminStatsOverviewResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;

/**
 * 管理后台统计聚合查询（JdbcTemplate，与 admin 域一致）。
 */
@Repository
public class AdminStatsMapper {

    private final JdbcTemplate jdbc;

    public AdminStatsMapper(DataSource source) { jdbc = new JdbcTemplate(source); }

    public AdminStatsOverviewResponse overview() {
        var meetings = jdbc.queryForObject("""
            SELECT
              count(*) FILTER (WHERE status='RUNNING') AS running_count,
              COALESCE(sum(EXTRACT(EPOCH FROM (now() - started_at))) FILTER (WHERE status='RUNNING' AND started_at IS NOT NULL), 0) AS running_secs,
              count(*) FILTER (WHERE status='SCHEDULED') AS scheduled_count,
              COALESCE(sum(EXTRACT(EPOCH FROM (scheduled_end_time - scheduled_start_time))) FILTER (WHERE status='SCHEDULED'), 0) AS scheduled_secs,
              count(*) FILTER (WHERE status='ENDED') AS ended_count,
              COALESCE(sum(EXTRACT(EPOCH FROM (ended_at - started_at))) FILTER (WHERE status='ENDED' AND ended_at IS NOT NULL AND started_at IS NOT NULL), 0) AS ended_secs
            FROM meeting
            """, (rs, n) -> new AdminStatsOverviewResponse(
                new AdminStatsOverviewResponse.Group(rs.getLong("running_count"), rs.getLong("running_secs")),
                new AdminStatsOverviewResponse.Group(rs.getLong("scheduled_count"), rs.getLong("scheduled_secs")),
                new AdminStatsOverviewResponse.Group(rs.getLong("ended_count"), rs.getLong("ended_secs")),
                null));
        var users = jdbc.queryForObject("""
            SELECT count(*) AS total,
              count(*) FILTER (WHERE status='APPROVED') AS approved,
              count(*) FILTER (WHERE status='PENDING') AS pending,
              count(*) FILTER (WHERE status='DISABLED') AS disabled,
              count(*) FILTER (WHERE status='REJECTED') AS rejected
            FROM user_account
            """, (rs, n) -> new AdminStatsOverviewResponse.Users(
                rs.getLong("total"), rs.getLong("approved"), rs.getLong("pending"),
                rs.getLong("disabled"), rs.getLong("rejected")));
        return new AdminStatsOverviewResponse(meetings.running(), meetings.scheduled(), meetings.ended(), users);
    }
}
