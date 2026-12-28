package com.laptopoptimizer.dto;

public record InstalledAppDto(
        String id,
        String name,
        String publisher,
        String version,
        String installDate,
        long estimatedSizeBytes,
        String scope,
        String source,
        boolean uninstallSupported,
        String note
) {
}
