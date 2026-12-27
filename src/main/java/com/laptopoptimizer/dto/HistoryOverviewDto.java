package com.laptopoptimizer.dto;

import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;

import java.time.Instant;
import java.util.List;

public record HistoryOverviewDto(
        long totalReclaimedBytes,
        long totalFilesDeleted,
        long totalBoostRuns,
        List<HistoryEntryDto> entries
) {
    public record HistoryEntryDto(
            Long id,
            OperationType operationType,
            OperationStatus status,
            Instant executedAt,
            String summary,
            long bytesReclaimed,
            long filesDeleted,
            long filesSkipped,
            double memoryFreedMb,
            long durationMs,
            String details
    ) {
    }
}
