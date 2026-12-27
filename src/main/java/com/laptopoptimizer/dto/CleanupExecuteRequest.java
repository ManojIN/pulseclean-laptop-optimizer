package com.laptopoptimizer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record CleanupExecuteRequest(
        @NotEmpty(message = "Select at least one cleanup target")
        List<String> targetIds,
        @Min(0) @Max(8760) int minAgeHours,
        boolean dryRun
) {
}
