package com.laptopoptimizer.service.performance;

import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

/**
 * Prevents terminating critical Windows system processes or the PulseClean JVM itself.
 */
@Component
public class ProcessGuard {

    private static final Set<String> PROTECTED_PROCESSES = Set.of(
            "system",
            "idle",
            "system idle process",
            "registry",
            "smss",
            "csrss",
            "wininit",
            "services",
            "lsass",
            "lsm",
            "svchost",
            "winlogon",
            "fontdrvhost",
            "dwm",
            "explorer",
            "sihost",
            "ctfmon",
            "taskhostw",
            "runtimebroker",
            "searchindexer",
            "spoolsv",
            "audiodg",
            "msmpeng",
            "nissrv",
            "securityhealthservice",
            "securityhealthsystray",
            "memory compression",
            "vmmem",
            "wslservice",
            "dashost",
            "conhost"
    );

    public ProtectionCheck evaluate(long pid, String rawName) {
        long selfPid = ProcessHandle.current().pid();
        if (pid <= 4) {
            return new ProtectionCheck(false, "Core Windows kernel PID");
        }
        if (pid == selfPid) {
            return new ProtectionCheck(false, "PulseClean application process");
        }
        if (rawName == null || rawName.isBlank()) {
            return new ProtectionCheck(false, "Unnamed system process");
        }
        String normalized = rawName.toLowerCase(Locale.ROOT).trim();
        if (normalized.endsWith(".exe")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        }
        if (PROTECTED_PROCESSES.contains(normalized)) {
            return new ProtectionCheck(false, "Critical Windows OS process");
        }
        return new ProtectionCheck(true, "User-space application");
    }

    public record ProtectionCheck(boolean killable, String reason) {
    }
}
