package com.laptopoptimizer.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record DuplicateDeleteRequest(
        @NotNull AnalysisScope scope,
        @NotEmpty List<String> pathsToDelete
) {
}
