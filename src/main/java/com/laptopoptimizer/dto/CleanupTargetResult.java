package com.laptopoptimizer.dto;

import java.util.List;

public record CleanupTargetResult(
        String targetId,
        String name,
        CleanupCategory category,
        String description,
        List<String> resolvedPaths,
        TargetAccessStatus status,
        boolean selectedByDefault,
        boolean requiresConfirmation,
        long eligibleFiles,
        long deletedFiles,
        long skippedFiles,
        long reclaimableBytes,
        long reclaimedBytes,
        String note
) {
}
