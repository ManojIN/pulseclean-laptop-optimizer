package com.laptopoptimizer.dto;

import java.time.Instant;
import java.util.List;

public record CleanupReport(
        boolean dryRun,
        Instant executedAt,
        int minAgeHours,
        long durationMs,
        long totalEligibleFiles,
        long totalDeletedFiles,
        long totalSkippedFiles,
        long totalReclaimableBytes,
        long totalReclaimedBytes,
        List<CleanupTargetResult> targets,
        List<CleanupSampleFile> largestFiles,
        String message
) {
}
