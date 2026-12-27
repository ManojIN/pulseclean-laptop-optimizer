package com.laptopoptimizer.dto;

import java.time.Instant;
import java.util.List;

public record TurboBoostReport(
        Instant executedAt,
        boolean overallSuccess,
        long durationMs,
        long diskReclaimedBytes,
        long filesDeleted,
        long filesSkipped,
        double memoryBeforeFreeMb,
        double memoryAfterFreeMb,
        double memoryFreedMb,
        boolean dnsFlushed,
        String powerPlanStatus,
        List<PerformanceActionResult> actions,
        String summary
) {
}
