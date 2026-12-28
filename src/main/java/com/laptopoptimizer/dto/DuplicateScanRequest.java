package com.laptopoptimizer.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record DuplicateScanRequest(
        @NotNull AnalysisScope scope,
        @Min(1024) long minSizeBytes
) {
}
