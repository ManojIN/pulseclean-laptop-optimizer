package com.laptopoptimizer.dto;

public record ProcessInfoDto(
        long pid,
        String name,
        double memoryMb,
        double cpuSeconds,
        String executablePath,
        boolean killable,
        String protectionReason
) {
}
