package com.laptopoptimizer.dto;

import java.time.Instant;
import java.util.List;

public record DuplicateScanReport(
        AnalysisScope scope,
        String scannedPath,
        long scannedFiles,
        int duplicateGroupsCount,
        int duplicateFilesCount,
        long wastedBytes,
        long durationMs,
        boolean truncated,
        List<DuplicateGroup> groups
) {
    public record DuplicateGroup(
            String sha256,
            long sizeBytes,
            long wastedBytes,
            List<DuplicateFileEntry> files
    ) {
    }

    public record DuplicateFileEntry(
            String path,
            String fileName,
            Instant lastModified
    ) {
    }
}
