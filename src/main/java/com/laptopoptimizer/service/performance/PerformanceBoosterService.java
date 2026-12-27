package com.laptopoptimizer.service.performance;

import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.CleanupReport;
import com.laptopoptimizer.dto.PerformanceActionResult;
import com.laptopoptimizer.dto.TurboBoostReport;
import com.laptopoptimizer.dto.TurboBoostRequest;
import com.laptopoptimizer.service.cleanup.CleanupTargetRegistry;
import com.laptopoptimizer.service.cleanup.TempCleanupService;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import com.laptopoptimizer.service.telemetry.SystemTelemetryService;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Executes safe laptop performance enhancements: DNS cache flush, working-set memory trim,
 * and coordinated one-click Turbo Boost runs.
 */
@Service
public class PerformanceBoosterService {

    private final WindowsCommandExecutor commandExecutor;
    private final SystemTelemetryService telemetryService;
    private final TempCleanupService cleanupService;
    private final CleanupTargetRegistry targetRegistry;
    private final PowerPlanService powerPlanService;
    private final OptimizationHistoryService historyService;

    public PerformanceBoosterService(
            WindowsCommandExecutor commandExecutor,
            SystemTelemetryService telemetryService,
            TempCleanupService cleanupService,
            CleanupTargetRegistry targetRegistry,
            PowerPlanService powerPlanService,
            OptimizationHistoryService historyService
    ) {
        this.commandExecutor = commandExecutor;
        this.telemetryService = telemetryService;
        this.cleanupService = cleanupService;
        this.targetRegistry = targetRegistry;
        this.powerPlanService = powerPlanService;
        this.historyService = historyService;
    }

    public PerformanceActionResult flushDns() {
        return flushDns(false);
    }

    public PerformanceActionResult flushDns(boolean allowElevationPrompt) {
        return flushDnsInternal(true, allowElevationPrompt);
    }

    public PerformanceActionResult trimMemory() {
        return trimMemoryInternal(true);
    }

    public TurboBoostReport runTurboBoost(TurboBoostRequest request) {
        long startNs = System.nanoTime();
        Instant executedAt = Instant.now();
        double beforeFreeMb = telemetryService.getFreeRamMb();

        List<PerformanceActionResult> actions = new ArrayList<>();
        long diskReclaimedBytes = 0;
        long filesDeleted = 0;
        long filesSkipped = 0;
        boolean dnsFlushed = false;
        boolean dnsElevationNeeded = false;
        String powerPlanStatus = "Unchanged";
        boolean overallSuccess = true;

        if (request.cleanTemp()) {
            List<String> targetIds = (request.cleanupTargetIds() == null || request.cleanupTargetIds().isEmpty())
                    ? targetRegistry.getDefaultSelectedIds()
                    : request.cleanupTargetIds();
            CleanupReport cleanReport = cleanupService.cleanTargets(
                    targetIds,
                    Math.max(0, request.minAgeHours()),
                    false,
                    OperationType.CLEANUP
            );
            diskReclaimedBytes = cleanReport.totalReclaimedBytes();
            filesDeleted = cleanReport.totalDeletedFiles();
            filesSkipped = cleanReport.totalSkippedFiles();
            actions.add(new PerformanceActionResult(
                    "TEMP_CLEANUP",
                    true,
                    cleanReport.message(),
                    beforeFreeMb,
                    telemetryService.getFreeRamMb(),
                    0.0,
                    cleanReport.durationMs(),
                    "Targets: " + String.join(", ", targetIds)
            ));
        }

        if (request.flushDns()) {
            PerformanceActionResult dnsRes = flushDnsInternal(false, request.elevateDns());
            dnsFlushed = dnsRes.success();
            dnsElevationNeeded = dnsRes.requiresElevation();
            overallSuccess &= dnsRes.success();
            actions.add(dnsRes);
        }

        if (request.trimMemory()) {
            PerformanceActionResult memRes = trimMemoryInternal(false);
            overallSuccess &= memRes.success();
            actions.add(memRes);
        }

        if (request.powerPlanGuid() != null && !request.powerPlanGuid().isBlank()) {
            PerformanceActionResult planRes = powerPlanService.activatePowerPlan(request.powerPlanGuid());
            powerPlanStatus = planRes.summary();
            overallSuccess &= planRes.success();
            actions.add(planRes);
        }

        double afterFreeMb = telemetryService.getFreeRamMb();
        double memoryFreedMb = round1(Math.max(0.0, afterFreeMb - beforeFreeMb));
        long durationMs = (System.nanoTime() - startNs) / 1_000_000L;

        String dnsStatusText = dnsFlushed
                ? "flushed"
                : (dnsElevationNeeded ? "skipped (requires Admin)" : "skipped");
        String summary = String.format(
                "Turbo Boost complete: %s disk reclaimed (%d files), %.1f MB RAM freed, DNS %s.",
                TempCleanupService.formatBytes(diskReclaimedBytes),
                filesDeleted,
                memoryFreedMb,
                dnsStatusText
        );

        historyService.record(
                OperationType.TURBO_BOOST,
                overallSuccess && filesSkipped == 0 ? OperationStatus.SUCCESS : OperationStatus.PARTIAL,
                summary,
                diskReclaimedBytes,
                filesDeleted,
                filesSkipped,
                memoryFreedMb,
                durationMs,
                "Actions executed: " + actions.size()
        );

        return new TurboBoostReport(
                executedAt,
                overallSuccess,
                durationMs,
                diskReclaimedBytes,
                filesDeleted,
                filesSkipped,
                beforeFreeMb,
                afterFreeMb,
                memoryFreedMb,
                dnsFlushed,
                powerPlanStatus,
                actions,
                summary
        );
    }

    private PerformanceActionResult flushDnsInternal(boolean recordHistory, boolean allowElevationPrompt) {
        long startNs = System.nanoTime();
        if (commandExecutor.isMac()) {
            WindowsCommandExecutor.CommandResult macRes = commandExecutor.execute(List.of("dscacheutil", "-flushcache"));
            long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
            boolean ok = macRes.isSuccess();
            String msg = ok
                    ? "macOS directory service DNS cache flushed (run 'sudo killall -HUP mDNSResponder' if needed for system resolver)."
                    : "macOS DNS flush failed: " + (macRes.stderr().isBlank() ? macRes.stdout() : macRes.stderr());
            if (recordHistory) {
                historyService.record(OperationType.DNS_FLUSH, ok ? OperationStatus.SUCCESS : OperationStatus.FAILED,
                        msg, 0, 0, 0, 0.0, durationMs, macRes.stdout());
            }
            return new PerformanceActionResult("DNS_FLUSH", ok, false, msg, 0, 0, 0, durationMs, macRes.stdout());
        }
        if (commandExecutor.isLinux()) {
            WindowsCommandExecutor.CommandResult linuxRes = commandExecutor.execute(List.of("resolvectl", "flush-caches"));
            long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
            boolean ok = linuxRes.isSuccess();
            boolean needsAuth = !ok && isElevationError(linuxRes);
            String err = linuxRes.stderr().isBlank() ? linuxRes.stdout() : linuxRes.stderr();
            String msg = ok
                    ? "Linux systemd-resolved DNS cache flushed successfully."
                    : (needsAuth
                        ? "DNS flush requires root/sudo permission on Linux ('sudo resolvectl flush-caches')."
                        : "Linux DNS flush unavailable: " + err);
            if (recordHistory) {
                historyService.record(OperationType.DNS_FLUSH, ok ? OperationStatus.SUCCESS : OperationStatus.FAILED,
                        msg, 0, 0, 0, 0.0, durationMs, err);
            }
            return new PerformanceActionResult("DNS_FLUSH", ok, needsAuth, msg, 0, 0, 0, durationMs, err);
        }
        if (!commandExecutor.isWindows()) {
            return new PerformanceActionResult(
                    "DNS_FLUSH",
                    false,
                    false,
                    "DNS cache flush is not supported on this OS.",
                    0, 0, 0, 0,
                    "Unsupported OS"
            );
        }

        WindowsCommandExecutor.CommandResult res = commandExecutor.execute(List.of("ipconfig", "/flushdns"));
        boolean success = res.isSuccess();
        boolean needsElevation = !success && isElevationError(res);
        String details = res.stdout();
        String summary;

        if (success) {
            summary = "Windows DNS resolver cache flushed successfully.";
        } else if (needsElevation && allowElevationPrompt) {
            WindowsCommandExecutor.CommandResult uacRes = commandExecutor.executePowerShell(
                    "try { " +
                    "$p = Start-Process -FilePath 'ipconfig.exe' -ArgumentList '/flushdns' -Verb RunAs -WindowStyle Hidden -Wait -PassThru -ErrorAction Stop; " +
                    "if ($p.ExitCode -eq 0) { Write-Output 'UAC_FLUSH_OK'; exit 0 } else { Write-Error \"ipconfig exited with $($p.ExitCode)\"; exit 1 } " +
                    "} catch { Write-Error $_.Exception.Message; exit 1 }",
                    30
            );
            if (uacRes.isSuccess()) {
                success = true;
                needsElevation = false;
                summary = "Windows DNS resolver cache flushed via Administrator elevation.";
                details = "Elevated UAC run succeeded.";
            } else {
                String uacErr = uacRes.stderr().isBlank() ? uacRes.stdout() : uacRes.stderr();
                summary = "DNS flush canceled or elevation declined: " + uacErr;
                details = uacErr;
            }
        } else if (needsElevation) {
            summary = "DNS cache flush requires Windows Administrator permission.";
            details = "Approve via UAC prompt or launch PulseClean using run-as-admin.bat.";
        } else {
            String err = res.stderr().isBlank() ? res.stdout() : res.stderr();
            summary = "DNS cache flush failed: " + err;
            details = err;
        }

        long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
        if (recordHistory) {
            historyService.record(
                    OperationType.DNS_FLUSH,
                    success ? OperationStatus.SUCCESS : OperationStatus.FAILED,
                    summary,
                    0, 0, 0, 0.0, durationMs,
                    details
            );
        }

        return new PerformanceActionResult(
                "DNS_FLUSH",
                success,
                needsElevation,
                summary,
                0, 0, 0,
                durationMs,
                details
        );
    }

    private boolean isElevationError(WindowsCommandExecutor.CommandResult res) {
        String combined = (res.stdout() + " " + res.stderr()).toLowerCase(Locale.ROOT);
        return combined.contains("elevation") || combined.contains("administrator") || combined.contains("access is denied");
    }

    private PerformanceActionResult trimMemoryInternal(boolean recordHistory) {
        long startNs = System.nanoTime();
        double beforeFreeMb = telemetryService.getFreeRamMb();

        System.gc();

        String details;
        boolean success = true;
        if (commandExecutor.isWindows()) {
            long selfPid = ProcessHandle.current().pid();
            String psScript =
                    "$sig = '[DllImport(\"psapi.dll\")] public static extern bool EmptyWorkingSet(IntPtr hProcess);'; " +
                    "$win32 = Add-Type -MemberDefinition $sig -Name Win32MemTrim -Namespace PulseClean -PassThru; " +
                    "$protected = @('System','Idle','Registry','smss','csrss','wininit','services','lsass','svchost','winlogon','dwm','explorer','Memory Compression','MsMpEng','SecurityHealthService'); " +
                    "$trimmed = 0; " +
                    "Get-Process | Where-Object { $_.Id -gt 4 -and $_.Id -ne " + selfPid + " -and $_.WorkingSet64 -gt 26214400 -and ($protected -notcontains $_.ProcessName) } | ForEach-Object { " +
                    "  try { if ($_.Handle -ne [IntPtr]::Zero -and $win32::EmptyWorkingSet($_.Handle)) { $trimmed++ } } catch {} " +
                    "}; " +
                    "Write-Output \"TRIMMED=$trimmed\"";

            WindowsCommandExecutor.CommandResult res = commandExecutor.executePowerShell(psScript);
            if (res.isSuccess()) {
                details = res.stdout().trim();
            } else {
                success = false;
                details = res.stderr().isBlank() ? "Working set trim command failed" : res.stderr();
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        } else {
            details = "JVM GC triggered (macOS/Linux manage native process working sets automatically).";
        }

        double afterFreeMb = telemetryService.getFreeRamMb();
        double freedMb = round1(Math.max(0.0, afterFreeMb - beforeFreeMb));
        long durationMs = (System.nanoTime() - startNs) / 1_000_000L;

        String summary = success
                ? String.format("Memory working sets optimized (%.1f MB RAM reclaimed; %.1f MB now free).", freedMb, afterFreeMb)
                : "Memory trim completed with warnings: " + details;

        if (recordHistory) {
            historyService.record(
                    OperationType.MEMORY_TRIM,
                    success ? OperationStatus.SUCCESS : OperationStatus.PARTIAL,
                    summary,
                    0, 0, 0, freedMb, durationMs,
                    details
            );
        }

        return new PerformanceActionResult(
                "MEMORY_TRIM",
                success,
                summary,
                beforeFreeMb,
                afterFreeMb,
                freedMb,
                durationMs,
                details
        );
    }

    private double round1(double val) {
        return Math.round(val * 10.0) / 10.0;
    }
}
