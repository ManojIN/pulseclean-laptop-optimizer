package com.laptopoptimizer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;

public record TurboBoostRequest(
        List<String> cleanupTargetIds,
        @Min(0) @Max(8760) int minAgeHours,
        boolean cleanTemp,
        boolean flushDns,
        boolean elevateDns,
        boolean trimMemory,
        String powerPlanGuid
) {
    public TurboBoostRequest(
            List<String> cleanupTargetIds,
            int minAgeHours,
            boolean cleanTemp,
            boolean flushDns,
            boolean trimMemory,
            String powerPlanGuid
    ) {
        this(cleanupTargetIds, minAgeHours, cleanTemp, flushDns, false, trimMemory, powerPlanGuid);
    }
}
