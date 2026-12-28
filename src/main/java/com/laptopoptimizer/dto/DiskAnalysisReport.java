package com.laptopoptimizer.dto;

import java.util.List;

public record DiskAnalysisReport(
        AnalysisScope scope,
        String scannedPath,
        long totalFiles,
        long totalBytes,
        long durationMs,
        boolean truncated,
        List<CategoryStat> categories,
        List<AnalyzedFile> largestFiles
) {
    public record CategoryStat(
            String name,
            long fileCount,
            long totalBytes,
            double percent
    ) {
    }

    public record AnalyzedFile(
            String fileName,
            String fullPath,
            String category,
            long sizeBytes,
            long ageHours
    ) {
    }
}
