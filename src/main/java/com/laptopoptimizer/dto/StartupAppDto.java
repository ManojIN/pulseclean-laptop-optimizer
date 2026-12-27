package com.laptopoptimizer.dto;

public record StartupAppDto(
        String name,
        String command,
        String location,
        String impactLevel,
        String recommendation
) {
}
