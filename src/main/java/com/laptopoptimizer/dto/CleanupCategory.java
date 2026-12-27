package com.laptopoptimizer.dto;

public enum CleanupCategory {
    SYSTEM_TEMP("System Temp"),
    BROWSER_CACHE("Browser Caches"),
    DIAGNOSTICS("Crash & Error Logs"),
    DEV_CACHE("Developer Tool Temp"),
    RECYCLE_BIN("Recycle Bin");

    private final String displayName;

    CleanupCategory(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
