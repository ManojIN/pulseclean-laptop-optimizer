package com.laptopoptimizer.dto;

public enum AnalysisScope {
    DOWNLOADS("Downloads", "Downloaded installers, archives, media, and documents"),
    DOCUMENTS("Documents", "Personal documents, PDFs, spreadsheets, and project files"),
    DESKTOP("Desktop", "Files and shortcuts placed on your Desktop"),
    PICTURES("Pictures", "Photos, screenshots, and saved images"),
    VIDEOS("Videos", "Recorded clips, movies, and screen captures"),
    TEMP("Temp Folder", "System/user temporary scratch directory"),
    USER_PROFILE("User Home (Top 6 levels)", "Broad overview of your home folder (skips OS/AppData internals)");

    private final String displayName;
    private final String description;

    AnalysisScope(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}
