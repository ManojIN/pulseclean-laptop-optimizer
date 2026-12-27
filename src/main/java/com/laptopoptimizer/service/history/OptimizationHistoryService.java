package com.laptopoptimizer.service.history;

import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.domain.OptimizationHistory;
import com.laptopoptimizer.dto.HistoryOverviewDto;
import com.laptopoptimizer.repository.OptimizationHistoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class OptimizationHistoryService {

    private final OptimizationHistoryRepository repository;

    public OptimizationHistoryService(OptimizationHistoryRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public OptimizationHistory record(
            OperationType type,
            OperationStatus status,
            String summary,
            long bytesReclaimed,
            long filesDeleted,
            long filesSkipped,
            double memoryFreedMb,
            long durationMs,
            String details
    ) {
        OptimizationHistory entry = new OptimizationHistory();
        entry.setOperationType(type);
        entry.setStatus(status);
        entry.setExecutedAt(Instant.now());
        entry.setSummary(truncate(summary, 500));
        entry.setBytesReclaimed(Math.max(0L, bytesReclaimed));
        entry.setFilesDeleted(Math.max(0L, filesDeleted));
        entry.setFilesSkipped(Math.max(0L, filesSkipped));
        entry.setMemoryFreedMb(Math.max(0.0, memoryFreedMb));
        entry.setDurationMs(Math.max(0L, durationMs));
        entry.setDetails(truncate(details, 2000));
        return repository.save(entry);
    }

    @Transactional(readOnly = true)
    public HistoryOverviewDto getOverview() {
        List<HistoryOverviewDto.HistoryEntryDto> entries = repository.findTop50ByOrderByExecutedAtDesc()
                .stream()
                .map(e -> new HistoryOverviewDto.HistoryEntryDto(
                        e.getId(),
                        e.getOperationType(),
                        e.getStatus(),
                        e.getExecutedAt(),
                        e.getSummary(),
                        e.getBytesReclaimed(),
                        e.getFilesDeleted(),
                        e.getFilesSkipped(),
                        e.getMemoryFreedMb(),
                        e.getDurationMs(),
                        e.getDetails()
                ))
                .toList();

        return new HistoryOverviewDto(
                repository.sumReclaimedBytes(),
                repository.sumFilesDeleted(),
                repository.countTurboBoosts(),
                entries
        );
    }

    @Transactional
    public void clearAll() {
        repository.deleteAll();
    }

    private String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen - 3) + "...";
    }
}
