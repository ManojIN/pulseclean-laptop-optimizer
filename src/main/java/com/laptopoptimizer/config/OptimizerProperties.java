package com.laptopoptimizer.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.Map;

/**
 * Externalized configuration properties for temp cleanup targets, scanning limits,
 * system command timeouts, and optional login protection.
 */
@ConfigurationProperties(prefix = "optimizer")
public class OptimizerProperties {

    private int scanSampleLimit = 30;
    private int defaultMinAgeHours = 24;
    private int commandTimeoutSeconds = 10;
    private boolean enableScheduler = true;
    private boolean portalMode = false;
    private boolean autoOpenBrowser = false;
    private boolean authEnabled = false;
    private String adminUsername = "admin";
    private String adminPassword = "";
    /**
     * Optional per-target path overrides (primarily for safe integration testing).
     */
    private Map<String, String> targetPathOverrides = new HashMap<>();

    public int getScanSampleLimit() {
        return scanSampleLimit;
    }

    public void setScanSampleLimit(int scanSampleLimit) {
        this.scanSampleLimit = scanSampleLimit;
    }

    public int getDefaultMinAgeHours() {
        return defaultMinAgeHours;
    }

    public void setDefaultMinAgeHours(int defaultMinAgeHours) {
        this.defaultMinAgeHours = defaultMinAgeHours;
    }

    public int getCommandTimeoutSeconds() {
        return commandTimeoutSeconds;
    }

    public void setCommandTimeoutSeconds(int commandTimeoutSeconds) {
        this.commandTimeoutSeconds = commandTimeoutSeconds;
    }

    public boolean isEnableScheduler() {
        return enableScheduler;
    }

    public void setEnableScheduler(boolean enableScheduler) {
        this.enableScheduler = enableScheduler;
    }

    public boolean isPortalMode() {
        return portalMode;
    }

    public void setPortalMode(boolean portalMode) {
        this.portalMode = portalMode;
    }

    public boolean isAutoOpenBrowser() {
        return autoOpenBrowser;
    }

    public void setAutoOpenBrowser(boolean autoOpenBrowser) {
        this.autoOpenBrowser = autoOpenBrowser;
    }

    public boolean isAuthEnabled() {
        return authEnabled;
    }

    public void setAuthEnabled(boolean authEnabled) {
        this.authEnabled = authEnabled;
    }

    public String getAdminUsername() {
        return adminUsername;
    }

    public void setAdminUsername(String adminUsername) {
        this.adminUsername = adminUsername;
    }

    public String getAdminPassword() {
        return adminPassword;
    }

    public void setAdminPassword(String adminPassword) {
        this.adminPassword = adminPassword;
    }

    public Map<String, String> getTargetPathOverrides() {
        return targetPathOverrides;
    }

    public void setTargetPathOverrides(Map<String, String> targetPathOverrides) {
        this.targetPathOverrides = targetPathOverrides;
    }
}
