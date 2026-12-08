package com.jitsimeet.api.admin.dto;

import java.time.Instant;
import java.util.List;

/**
 * 会议服务状态列表。
 */
public record AdminServicesResponse(List<Entry> services) {

    /** 单个服务状态。 */
    public record Entry(String name, String status, Instant lastCheckAt, long restartCount) {}
}
