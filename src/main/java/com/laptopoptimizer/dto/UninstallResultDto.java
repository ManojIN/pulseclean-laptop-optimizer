package com.laptopoptimizer.dto;

public record UninstallResultDto(
        boolean success,
        String appName,
        String message,
        boolean launchedInteractive
) {
}
