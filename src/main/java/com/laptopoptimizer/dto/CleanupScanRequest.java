package com.laptopoptimizer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;

public record CleanupScanRequest(
        List<String> targetIds,
        @Min(0) @Max(8760) int minAgeHours
) {
}
