package com.laptopoptimizer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;

import java.time.Instant;
import java.util.List;

public record AutomationPolicyDto(
        boolean enabled,
        @Min(15) @Max(10080) int intervalMinutes,
        @Min(1) @Max(8760) int minAgeHours,
        @NotEmpty(message = "Select at least one target for scheduled cleanup")
        List<String> targetIds,
        boolean flushDnsOnSchedule,
        Instant lastRunAt,
        Instant nextRunAt
) {
}
