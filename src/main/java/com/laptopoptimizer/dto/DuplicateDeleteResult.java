package com.laptopoptimizer.dto;

public record DuplicateDeleteResult(
        int deletedCount,
        int skippedCount,
        long reclaimedBytes,
        String message
) {
}
