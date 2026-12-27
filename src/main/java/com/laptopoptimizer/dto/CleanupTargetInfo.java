package com.laptopoptimizer.dto;

import java.util.List;

public record CleanupTargetInfo(
        String id,
        String name,
        CleanupCategory category,
        String description,
        List<String> resolvedPaths,
        boolean selectedByDefault,
        boolean requiresConfirmation,
        boolean specialShell
) {
}
