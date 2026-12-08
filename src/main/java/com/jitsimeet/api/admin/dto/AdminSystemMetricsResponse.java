package com.jitsimeet.api.admin.dto;

import java.util.List;

/**
 * 管理后台服务器资源指标。
 */
public record AdminSystemMetricsResponse(double cpuPercent, Memory memory, List<Disk> disks, Network network) {

    /** 内存用量。 */
    public record Memory(long usedBytes, long totalBytes, double percent) {}

    /** 单个挂载点的磁盘用量。 */
    public record Disk(String mount, long usedBytes, long totalBytes, double percent) {}

    /** 网络累计收发与速率（字节/秒，首次采样速率为 0）。 */
    public record Network(long rxBytes, long txBytes, double rxPerSec, double txPerSec) {}
}
