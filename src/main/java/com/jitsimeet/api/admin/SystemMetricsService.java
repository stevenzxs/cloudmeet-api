package com.jitsimeet.api.admin;

import com.jitsimeet.api.admin.dto.AdminSystemMetricsResponse;
import org.springframework.stereotype.Service;
import oshi.SystemInfo;

import java.util.ArrayList;

/**
 * 服务器资源指标采集（OSHI 应用内采集，CPU/内存/磁盘/网络）。
 * CPU 与网络速率依赖两次采样的差值，因此在实例内保持上次采样状态。
 */
@Service
public class SystemMetricsService {

    private final SystemInfo systemInfo = new SystemInfo();
    private long[] previousCpuTicks;
    private long previousSampleNanos;
    private long previousRx = -1;
    private long previousTx = -1;

    public synchronized AdminSystemMetricsResponse sample() {
        var hardware = systemInfo.getHardware();

        var processor = hardware.getProcessor();
        var ticks = processor.getSystemCpuLoadTicks();
        double cpu = previousCpuTicks == null ? processor.getSystemCpuLoadBetweenTicks(processor.getSystemCpuLoadTicks())
            : processor.getSystemCpuLoadBetweenTicks(previousCpuTicks);
        previousCpuTicks = ticks;
        double cpuPercent = clampPercent(cpu * 100);

        var memory = hardware.getMemory();
        long memTotal = memory.getTotal();
        long memUsed = memTotal - memory.getAvailable();
        var memoryPart = new AdminSystemMetricsResponse.Memory(memUsed, memTotal, percent(memUsed, memTotal));

        var disks = new ArrayList<AdminSystemMetricsResponse.Disk>();
        var seen = new java.util.HashSet<String>();
        for (var store : systemInfo.getOperatingSystem().getFileSystem().getFileStores()) {
            long total = store.getTotalSpace();
            if (total <= 0) continue;
            String mount = store.getMount();
            if (!seen.add(mount)) continue;
            long free = store.getUsableSpace();
            long used = total - free;
            if (used < 0) continue;
            disks.add(new AdminSystemMetricsResponse.Disk(mount, used, total, percent(used, total)));
        }

        long rx = 0;
        long tx = 0;
        for (var net : hardware.getNetworkIFs()) {
            net.updateAttributes();
            rx += net.getBytesRecv();
            tx += net.getBytesSent();
        }
        long now = System.nanoTime();
        double rxPerSec = 0;
        double txPerSec = 0;
        if (previousRx >= 0 && now > previousSampleNanos) {
            double seconds = (now - previousSampleNanos) / 1_000_000_000.0;
            rxPerSec = Math.max(0, (rx - previousRx) / seconds);
            txPerSec = Math.max(0, (tx - previousTx) / seconds);
        }
        previousRx = rx;
        previousTx = tx;
        previousSampleNanos = now;

        return new AdminSystemMetricsResponse(cpuPercent, memoryPart, disks,
            new AdminSystemMetricsResponse.Network(rx, tx, rxPerSec, txPerSec));
    }

    private static double percent(long used, long total) { return total <= 0 ? 0 : clampPercent(used * 100.0 / total); }

    private static double clampPercent(double value) {
        if (Double.isNaN(value) || value < 0) return 0;
        return Math.min(value, 100);
    }
}
