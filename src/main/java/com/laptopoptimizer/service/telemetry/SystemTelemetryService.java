package com.laptopoptimizer.service.telemetry;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.DiskDriveInfo;
import com.laptopoptimizer.dto.SystemTelemetrySnapshot;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import com.sun.management.OperatingSystemMXBean;
import org.springframework.stereotype.Service;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Collects live CPU, RAM, swap, disk, battery, and active Windows power plan telemetry.
 * Fast in-process OS metrics run on every poll; WMI/powercfg battery metadata is cached for 15s.
 */
@Service
public class SystemTelemetryService {

    private static final Duration POWER_CACHE_TTL = Duration.ofSeconds(15);
    private static final Pattern BATTERY_PATTERN = Pattern.compile("CHARGE=(\\d+|NONE)\\s+STATUS=(\\d+|NONE)");
    private static final Pattern ACTIVE_PLAN_PATTERN = Pattern.compile("\\(([^)]+)\\)\\s*\\*");
    private static final Pattern MAC_BATT_PATTERN = Pattern.compile("(\\d+)%\\s*;\\s*([^;]+)");
    private static final Pattern MAC_BOOT_SEC_PATTERN = Pattern.compile("sec\\s*=\\s*(\\d+)");

    private final WindowsCommandExecutor commandExecutor;
    private final OptimizerProperties properties;
    private final AtomicReference<CachedPowerMetadata> powerCache = new AtomicReference<>();
    private volatile double lastValidCpuPercent = 0.0;
    private volatile Instant cachedBootInstant = null;
    private volatile Boolean cachedElevated = null;

    public SystemTelemetryService(WindowsCommandExecutor commandExecutor, OptimizerProperties properties) {
        this.commandExecutor = commandExecutor;
        this.properties = properties;
        // Prime initial CPU load sample
        try {
            OperatingSystemMXBean osBean = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            osBean.getCpuLoad();
        } catch (Exception ignored) {
        }
    }

    public SystemTelemetrySnapshot captureSnapshot() {
        OperatingSystemMXBean osBean = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        double rawCpuLoad = osBean.getCpuLoad();
        double cpuPercent;
        if (rawCpuLoad >= 0.0) {
            cpuPercent = round1(Math.min(100.0, rawCpuLoad * 100.0));
            lastValidCpuPercent = cpuPercent;
        } else {
            cpuPercent = lastValidCpuPercent;
        }

        long totalRam = Math.max(1L, osBean.getTotalMemorySize());
        long freeRam = Math.max(0L, Math.min(totalRam, osBean.getFreeMemorySize()));
        long usedRam = totalRam - freeRam;
        double ramPercent = round1((usedRam * 100.0) / totalRam);

        long totalSwap = Math.max(0L, osBean.getTotalSwapSpaceSize());
        long freeSwap = Math.max(0L, Math.min(totalSwap, osBean.getFreeSwapSpaceSize()));

        List<DiskDriveInfo> disks = readDiskDrives();
        CachedPowerMetadata power = getPowerMetadata();

        double maxDiskPercent = disks.stream()
                .mapToDouble(DiskDriveInfo::usagePercent)
                .max()
                .orElse(0.0);

        HealthAssessment health = assessHealth(cpuPercent, ramPercent, maxDiskPercent);

        return new SystemTelemetrySnapshot(
                Instant.now(),
                resolveHostName(),
                System.getProperty("os.name", "Unknown OS"),
                System.getProperty("os.version", ""),
                System.getProperty("os.arch", ""),
                isProcessElevated(),
                properties.isDemoMode(),
                readUptimeFormatted(),
                health.score(),
                health.status(),
                health.advice(),
                cpuPercent,
                osBean.getAvailableProcessors(),
                totalRam,
                usedRam,
                freeRam,
                ramPercent,
                totalSwap,
                freeSwap,
                power.batteryPercent(),
                power.batteryStatus(),
                power.activePowerPlan(),
                disks
        );
    }

    public boolean isProcessElevated() {
        Boolean cached = cachedElevated;
        if (cached != null) {
            return cached;
        }
        boolean elevated = false;
        if (commandExecutor.isWindows()) {
            WindowsCommandExecutor.CommandResult res = commandExecutor.executePowerShell(
                    "([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)"
            );
            elevated = res.isSuccess() && "true".equalsIgnoreCase(res.stdout().trim());
        } else if (commandExecutor.isMac() || commandExecutor.isLinux()) {
            WindowsCommandExecutor.CommandResult res = commandExecutor.execute(List.of("id", "-u"));
            elevated = res.isSuccess() && "0".equals(res.stdout().trim());
        }
        cachedElevated = elevated;
        return elevated;
    }

    public double getFreeRamMb() {
        OperatingSystemMXBean osBean = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        return round1(osBean.getFreeMemorySize() / (1024.0 * 1024.0));
    }

    public void invalidatePowerCache() {
        powerCache.set(null);
    }

    private List<DiskDriveInfo> readDiskDrives() {
        List<DiskDriveInfo> list = new ArrayList<>();
        File[] roots = File.listRoots();
        if (roots == null) {
            return list;
        }
        for (File root : roots) {
            long total = root.getTotalSpace();
            if (total <= 0) {
                continue;
            }
            long free = root.getUsableSpace();
            long used = Math.max(0L, total - free);
            double usagePercent = round1((used * 100.0) / total);
            String label = "";
            try {
                FileStore store = Files.getFileStore(Path.of(root.toURI()));
                label = store.name() != null ? store.name() : "";
            } catch (Exception ignored) {
            }
            list.add(new DiskDriveInfo(root.getPath(), label, total, free, used, usagePercent));
        }
        return list;
    }

    private CachedPowerMetadata getPowerMetadata() {
        CachedPowerMetadata cached = powerCache.get();
        Instant now = Instant.now();
        if (cached != null && Duration.between(cached.capturedAt(), now).compareTo(POWER_CACHE_TTL) < 0) {
            return cached;
        }
        CachedPowerMetadata fresh = fetchPowerMetadata(now);
        powerCache.set(fresh);
        return fresh;
    }

    private CachedPowerMetadata fetchPowerMetadata(Instant now) {
        if (commandExecutor.isMac()) {
            return fetchMacPowerMetadata(now);
        }
        if (commandExecutor.isLinux()) {
            return fetchLinuxPowerMetadata(now);
        }
        if (!commandExecutor.isWindows()) {
            return new CachedPowerMetadata(now, null, "Desktop / Host", "System Default");
        }

        Integer batteryPercent = null;
        String batteryStatus = "AC Power / No Battery";
        WindowsCommandExecutor.CommandResult batRes = commandExecutor.executePowerShell(
                "$b = Get-CimInstance Win32_Battery -ErrorAction SilentlyContinue | Select-Object -First 1; " +
                        "if ($null -eq $b) { Write-Output 'CHARGE=NONE STATUS=NONE' } " +
                        "else { Write-Output \"CHARGE=$($b.EstimatedChargeRemaining) STATUS=$($b.BatteryStatus)\" }"
        );
        if (batRes.isSuccess()) {
            Matcher m = BATTERY_PATTERN.matcher(batRes.stdout());
            if (m.find() && !"NONE".equals(m.group(1))) {
                batteryPercent = Integer.parseInt(m.group(1));
                batteryStatus = mapBatteryStatus(m.group(2));
            }
        }

        String activePlan = "Balanced";
        WindowsCommandExecutor.CommandResult planRes = commandExecutor.execute(List.of("powercfg", "/getactivescheme"));
        if (planRes.isSuccess()) {
            Matcher pm = ACTIVE_PLAN_PATTERN.matcher(planRes.stdout() + " *");
            if (pm.find()) {
                activePlan = pm.group(1).trim();
            }
        }

        return new CachedPowerMetadata(now, batteryPercent, batteryStatus, activePlan);
    }

    private String mapBatteryStatus(String code) {
        return switch (code) {
            case "1" -> "On Battery";
            case "2" -> "Plugged In";
            case "3" -> "Fully Charged";
            case "4" -> "Low Battery";
            case "5" -> "Critical";
            case "6", "7", "8", "9" -> "Charging";
            default -> "Battery Active";
        };
    }

    private CachedPowerMetadata fetchMacPowerMetadata(Instant now) {
        Integer batteryPercent = null;
        String batteryStatus = "AC Power / Desktop";
        WindowsCommandExecutor.CommandResult res = commandExecutor.execute(List.of("pmset", "-g", "batt"));
        if (res.isSuccess()) {
            Matcher m = MAC_BATT_PATTERN.matcher(res.stdout());
            if (m.find()) {
                batteryPercent = Integer.parseInt(m.group(1));
                String raw = m.group(2).trim().toLowerCase();
                if (raw.contains("discharg")) {
                    batteryStatus = "On Battery";
                } else if (raw.contains("charg") && !raw.contains("not")) {
                    batteryStatus = "Charging";
                } else if (raw.contains("charged")) {
                    batteryStatus = "Fully Charged";
                } else {
                    batteryStatus = "Plugged In";
                }
            }
        }
        return new CachedPowerMetadata(now, batteryPercent, batteryStatus, "macOS Power");
    }

    private CachedPowerMetadata fetchLinuxPowerMetadata(Instant now) {
        Integer batteryPercent = null;
        String batteryStatus = "AC Power / Cloud";
        Path powerRoot = Path.of("/sys/class/power_supply");
        if (Files.isDirectory(powerRoot)) {
            try (var entries = Files.list(powerRoot)) {
                for (Path entry : entries.toList()) {
                    if (!entry.getFileName().toString().startsWith("BAT")) {
                        continue;
                    }
                    Path capFile = entry.resolve("capacity");
                    Path statFile = entry.resolve("status");
                    if (Files.isReadable(capFile)) {
                        batteryPercent = Integer.parseInt(Files.readString(capFile).trim());
                        batteryStatus = Files.isReadable(statFile) ? Files.readString(statFile).trim() : "Battery Active";
                        break;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return new CachedPowerMetadata(now, batteryPercent, batteryStatus, "Linux Default");
    }

    private String readUptimeFormatted() {
        long seconds = 0L;
        if (commandExecutor.isWindows()) {
            Instant boot = cachedBootInstant;
            if (boot == null) {
                WindowsCommandExecutor.CommandResult res = commandExecutor.executePowerShell(
                        "(Get-CimInstance Win32_OperatingSystem).LastBootUpTime.ToUniversalTime().ToString('o')"
                );
                if (res.isSuccess() && !res.stdout().isBlank()) {
                    try {
                        boot = Instant.parse(res.stdout().trim());
                        cachedBootInstant = boot;
                    } catch (Exception ignored) {
                    }
                }
            }
            if (boot != null) {
                seconds = Math.max(0L, Duration.between(boot, Instant.now()).getSeconds());
            }
        } else if (commandExecutor.isLinux()) {
            Path procUptime = Path.of("/proc/uptime");
            if (Files.isReadable(procUptime)) {
                try {
                    String first = Files.readString(procUptime).trim().split("\\s+")[0];
                    seconds = (long) Double.parseDouble(first);
                } catch (Exception ignored) {
                }
            }
        } else if (commandExecutor.isMac()) {
            WindowsCommandExecutor.CommandResult res = commandExecutor.execute(List.of("sysctl", "-n", "kern.boottime"));
            if (res.isSuccess()) {
                Matcher m = MAC_BOOT_SEC_PATTERN.matcher(res.stdout());
                if (m.find()) {
                    long bootEpoch = Long.parseLong(m.group(1));
                    seconds = Math.max(0L, Instant.now().getEpochSecond() - bootEpoch);
                }
            }
        }
        if (seconds <= 0) {
            seconds = ManagementFactory.getRuntimeMXBean().getUptime() / 1000L;
        }
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long mins = (seconds % 3600) / 60;
        if (days > 0) {
            return String.format("%dd %dh %dm", days, hours, mins);
        }
        return String.format("%dh %dm", hours, mins);
    }

    private HealthAssessment assessHealth(double cpuPercent, double ramPercent, double maxDiskPercent) {
        int score = 100;
        List<String> notes = new ArrayList<>();

        if (ramPercent >= 90) {
            score -= 26;
            notes.add("RAM usage is critical (" + ramPercent + "%) — trim memory or close heavy apps");
        } else if (ramPercent >= 80) {
            score -= 15;
            notes.add("RAM pressure is elevated (" + ramPercent + "%) — memory trim recommended");
        } else if (ramPercent >= 70) {
            score -= 7;
        }

        if (cpuPercent >= 85) {
            score -= 22;
            notes.add("CPU load is very high (" + cpuPercent + "%)");
        } else if (cpuPercent >= 65) {
            score -= 10;
            notes.add("CPU load is moderately high (" + cpuPercent + "%)");
        } else if (cpuPercent >= 45) {
            score -= 4;
        }

        if (maxDiskPercent >= 92) {
            score -= 24;
            notes.add("System drive nearly full (" + maxDiskPercent + "%) — run temp cleanup");
        } else if (maxDiskPercent >= 82) {
            score -= 12;
            notes.add("Disk usage above 80% — temp cleanup recommended");
        } else if (maxDiskPercent >= 70) {
            score -= 5;
        }

        score = Math.max(5, Math.min(100, score));
        String status = score >= 85 ? "Optimal" : (score >= 65 ? "Moderate Load" : "Needs Attention");
        String advice = notes.isEmpty()
                ? "System CPU, memory, and storage are running cleanly within healthy thresholds."
                : String.join("; ", notes) + ".";

        return new HealthAssessment(score, status, advice);
    }

    private String resolveHostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            String computerName = System.getenv("COMPUTERNAME");
            return (computerName != null && !computerName.isBlank()) ? computerName : "Laptop";
        }
    }

    private double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }

    private record CachedPowerMetadata(
            Instant capturedAt,
            Integer batteryPercent,
            String batteryStatus,
            String activePowerPlan
    ) {
    }

    private record HealthAssessment(int score, String status, String advice) {
    }
}
