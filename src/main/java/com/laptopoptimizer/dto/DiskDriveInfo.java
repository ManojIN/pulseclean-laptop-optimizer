package com.laptopoptimizer.dto;

public record DiskDriveInfo(
        String mount,
        String label,
        long totalBytes,
        long freeBytes,
        long usedBytes,
        double usagePercent
) {
}
