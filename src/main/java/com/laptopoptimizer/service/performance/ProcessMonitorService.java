package com.laptopoptimizer.service.performance;

import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.PerformanceActionResult;
import com.laptopoptimizer.dto.ProcessInfoDto;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import com.laptopoptimizer.service.telemetry.SystemTelemetryService;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Inspects top resource-consuming processes and safely terminates user-space processes
 * subject to ProcessGuard protection rules.
 */
@Service
public class ProcessMonitorService {

    private final WindowsCommandExecutor commandExecutor;
    private final ProcessGuard processGuard;
    private final SystemTelemetryService telemetryService;
    private final OptimizationHistoryService historyService;
    private final ObjectMapper objectMapper;

    public ProcessMonitorService(
            WindowsCommandExecutor commandExecutor,
            ProcessGuard processGuard,
            SystemTelemetryService telemetryService,
            OptimizationHistoryService historyService,
            ObjectMapper objectMapper
    ) {
        this.commandExecutor = commandExecutor;
        this.processGuard = processGuard;
        this.telemetryService = telemetryService;
        this.historyService = historyService;
        this.objectMapper = objectMapper;
    }

    public List<ProcessInfoDto> listTopProcesses(String sortBy, int limit) {
        int clampedLimit = Math.max(1, Math.min(100, limit));
        boolean sortCpu = "cpu".equalsIgnoreCase(sortBy);

        if (commandExecutor.isWindows()) {
            String sortProp = sortCpu ? "CPU" : "WorkingSet64";
            String script =
                    "$procs = @(Get-Process | Sort-Object " + sortProp + " -Descending | Select-Object -First " + clampedLimit + " " +
                    "@{N='pid';E={$_.Id}}, " +
                    "@{N='name';E={$_.ProcessName}}, " +
                    "@{N='memoryMb';E={[math]::Round($_.WorkingSet64 / 1MB, 1)}}, " +
                    "@{N='cpuSeconds';E={if ($null -eq $_.CPU) { 0 } else { [math]::Round($_.CPU, 1) }}}, " +
                    "@{N='path';E={try { $_.Path } catch { '' }}}); " +
                    "$procs | ConvertTo-Json -Depth 2";

            WindowsCommandExecutor.CommandResult res = commandExecutor.executePowerShell(script);
            if (res.isSuccess() && !res.stdout().isBlank()) {
                List<ProcessInfoDto> parsed = parseProcessJson(res.stdout());
                if (!parsed.isEmpty()) {
                    return parsed;
                }
            }
        }

        return listViaJavaProcessHandle(sortCpu, clampedLimit);
    }

    public PerformanceActionResult terminateProcess(long pid) {
        long startNs = System.nanoTime();
        ProcessHandle handle = ProcessHandle.of(pid)
                .orElseThrow(() -> new IllegalArgumentException("Process with PID " + pid + " is not running."));

        String rawName = handle.info().command()
                .map(cmd -> Path.of(cmd).getFileName().toString())
                .orElse("pid-" + pid);

        ProcessGuard.ProtectionCheck check = processGuard.evaluate(pid, rawName);
        if (!check.killable()) {
            throw new IllegalStateException("Cannot terminate protected process '" + rawName + "' (" + check.reason() + ").");
        }

        double beforeFreeMb = telemetryService.getFreeRamMb();
        boolean requested = handle.destroy();
        if (requested) {
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (handle.isAlive()) {
                requested = handle.destroyForcibly();
            }
        }

        double afterFreeMb = telemetryService.getFreeRamMb();
        double freedMb = Math.max(0.0, Math.round((afterFreeMb - beforeFreeMb) * 10.0) / 10.0);
        long durationMs = (System.nanoTime() - startNs) / 1_000_000L;

        boolean stopped = !handle.isAlive() || requested;
        String summary = stopped
                ? String.format("Terminated '%s' (PID %d).", rawName, pid)
                : String.format("Could not terminate '%s' (PID %d) — insufficient permissions.", rawName, pid);

        historyService.record(
                OperationType.PROCESS_STOP,
                stopped ? OperationStatus.SUCCESS : OperationStatus.FAILED,
                summary,
                0, 0, 0, freedMb, durationMs,
                "PID=" + pid + ", Process=" + rawName
        );

        return new PerformanceActionResult(
                "PROCESS_STOP",
                stopped,
                summary,
                beforeFreeMb,
                afterFreeMb,
                freedMb,
                durationMs,
                "Process: " + rawName
        );
    }

    private List<ProcessInfoDto> parseProcessJson(String json) {
        List<ProcessInfoDto> list = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root.isArray()) {
                for (JsonNode node : root) {
                    list.add(toProcessDto(node));
                }
            } else if (root.isObject()) {
                list.add(toProcessDto(root));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    private ProcessInfoDto toProcessDto(JsonNode node) {
        long pid = node.path("pid").asLong(0L);
        String name = node.path("name").asString("unknown");
        double memMb = node.path("memoryMb").asDouble(0.0);
        double cpuSec = node.path("cpuSeconds").asDouble(0.0);
        String path = node.path("path").asString("");
        ProcessGuard.ProtectionCheck check = processGuard.evaluate(pid, name);
        return new ProcessInfoDto(pid, name, memMb, cpuSec, path, check.killable(), check.reason());
    }

    private List<ProcessInfoDto> listViaJavaProcessHandle(boolean sortCpu, int limit) {
        Comparator<ProcessInfoDto> cmp = sortCpu
                ? Comparator.comparingDouble(ProcessInfoDto::cpuSeconds).reversed()
                : Comparator.comparingLong(ProcessInfoDto::pid);

        return ProcessHandle.allProcesses()
                .map(ph -> {
                    long pid = ph.pid();
                    String cmd = ph.info().command().orElse("");
                    String name = cmd.isBlank() ? "process-" + pid : Path.of(cmd).getFileName().toString();
                    double cpuSec = ph.info().totalCpuDuration().map(Duration::toMillis).orElse(0L) / 1000.0;
                    ProcessGuard.ProtectionCheck check = processGuard.evaluate(pid, name);
                    return new ProcessInfoDto(pid, name, 0.0, Math.round(cpuSec * 10.0) / 10.0,
                            cmd.toLowerCase(Locale.ROOT), check.killable(), check.reason());
                })
                .sorted(cmp)
                .limit(limit)
                .toList();
    }
}
