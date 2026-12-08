package com.jitsimeet.api.admin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AdminSystemMetricsTest {

    @Test
    void metricsArePresentAndSane() throws Exception {
        var service = new SystemMetricsService();
        var first = service.sample();

        assertTrue(first.cpuPercent() >= 0 && first.cpuPercent() <= 100, "cpuPercent in [0,100]");
        assertTrue(first.memory().totalBytes() > 0, "memory total present");
        assertTrue(first.memory().usedBytes() >= 0 && first.memory().usedBytes() <= first.memory().totalBytes());
        assertTrue(first.memory().percent() >= 0 && first.memory().percent() <= 100);
        assertFalse(first.disks().isEmpty(), "at least one disk");
        for (var disk : first.disks()) {
            assertTrue(disk.totalBytes() > 0, "disk total present: " + disk.mount());
            assertTrue(disk.percent() >= 0 && disk.percent() <= 100, "disk percent sane: " + disk.mount());
        }
        assertTrue(first.network().rxBytes() >= 0 && first.network().txBytes() >= 0);
        assertEquals(0, first.network().rxPerSec(), "first sample has no rate baseline");
        assertEquals(0, first.network().txPerSec(), "first sample has no rate baseline");

        Thread.sleep(1100);
        var second = service.sample();
        assertTrue(second.network().rxBytes() >= first.network().rxBytes(), "counters are cumulative");
        assertTrue(second.network().rxPerSec() >= 0 && Double.isFinite(second.network().rxPerSec()));
        assertTrue(second.network().txPerSec() >= 0 && Double.isFinite(second.network().txPerSec()));
    }
}
