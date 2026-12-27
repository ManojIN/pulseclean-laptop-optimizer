package com.laptopoptimizer.dto;

import java.time.Instant;
import java.util.List;

public record SystemTelemetrySnapshot(
        Instant capturedAt,
        String hostName,
        String osName,
        String osVersion,
        String architecture,
        boolean elevated,
        boolean demoMode,
        String uptimeFormatted,
        int healthScore,
        String healthStatus,
        String healthAdvice,
        double cpuLoadPercent,
        int logicalCores,
        long totalRamBytes,
        long usedRamBytes,
        long freeRamBytes,
        double ramUsagePercent,
        long totalSwapBytes,
        long freeSwapBytes,
        Integer batteryPercent,
        String batteryStatus,
        String activePowerPlan,
        List<DiskDriveInfo> disks
) {
}
