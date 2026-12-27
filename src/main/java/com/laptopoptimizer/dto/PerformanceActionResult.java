package com.laptopoptimizer.dto;

public record PerformanceActionResult(
        String action,
        boolean success,
        boolean requiresElevation,
        String summary,
        double memoryBeforeFreeMb,
        double memoryAfterFreeMb,
        double memoryFreedMb,
        long durationMs,
        String details
) {
    public PerformanceActionResult(
            String action,
            boolean success,
            String summary,
            double memoryBeforeFreeMb,
            double memoryAfterFreeMb,
            double memoryFreedMb,
            long durationMs,
            String details
    ) {
        this(action, success, false, summary, memoryBeforeFreeMb, memoryAfterFreeMb, memoryFreedMb, durationMs, details);
    }
}
