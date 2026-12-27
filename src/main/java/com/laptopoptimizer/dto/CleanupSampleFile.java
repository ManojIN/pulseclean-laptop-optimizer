package com.laptopoptimizer.dto;

public record CleanupSampleFile(
        String targetId,
        String fileName,
        String fullPath,
        long sizeBytes,
        long ageHours
) {
}
