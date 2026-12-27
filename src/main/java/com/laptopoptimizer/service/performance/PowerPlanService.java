package com.laptopoptimizer.service.performance;

import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.PerformanceActionResult;
import com.laptopoptimizer.dto.PowerPlanDto;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import com.laptopoptimizer.service.telemetry.SystemTelemetryService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inspects and switches Windows Power Schemes via powercfg using strict UUID validation.
 */
@Service
public class PowerPlanService {

    private static final Pattern SCHEME_LINE = Pattern.compile(
            "Power Scheme GUID:\\s*([0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})\\s+\\(([^)]+)\\)(\\s*\\*)?"
    );
    private static final Pattern STRICT_UUID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    );

    private final WindowsCommandExecutor commandExecutor;
    private final SystemTelemetryService telemetryService;
    private final OptimizationHistoryService historyService;

    public PowerPlanService(
            WindowsCommandExecutor commandExecutor,
            SystemTelemetryService telemetryService,
            OptimizationHistoryService historyService
    ) {
        this.commandExecutor = commandExecutor;
        this.telemetryService = telemetryService;
        this.historyService = historyService;
    }

    public List<PowerPlanDto> listPowerPlans() {
        if (!commandExecutor.isWindows()) {
            return List.of(new PowerPlanDto("default", "System Default", true));
        }
        WindowsCommandExecutor.CommandResult res = commandExecutor.execute(List.of("powercfg", "/list"));
        List<PowerPlanDto> plans = new ArrayList<>();
        if (res.isSuccess()) {
            for (String line : res.stdout().split("\\R")) {
                Matcher m = SCHEME_LINE.matcher(line);
                if (m.find()) {
                    String guid = m.group(1).trim();
                    String name = m.group(2).trim();
                    boolean active = m.group(3) != null && m.group(3).contains("*");
                    plans.add(new PowerPlanDto(guid, name, active));
                }
            }
        }
        return plans;
    }

    public PerformanceActionResult activatePowerPlan(String guid) {
        long startNs = System.nanoTime();
        if (guid == null || !STRICT_UUID.matcher(guid.trim()).matches()) {
            throw new IllegalArgumentException("Invalid Windows power plan GUID format.");
        }
        if (!commandExecutor.isWindows()) {
            return new PerformanceActionResult(
                    "POWER_PLAN", false, "Power plan switching is only supported on Windows.",
                    0, 0, 0, 0, "Non-Windows OS"
            );
        }

        String sanitizedGuid = guid.trim();
        WindowsCommandExecutor.CommandResult res = commandExecutor.execute(
                List.of("powercfg", "/setactive", sanitizedGuid)
        );
        long durationMs = (System.nanoTime() - startNs) / 1_000_000L;
        telemetryService.invalidatePowerCache();

        boolean success = res.isSuccess();
        String planName = listPowerPlans().stream()
                .filter(p -> p.guid().equalsIgnoreCase(sanitizedGuid))
                .map(PowerPlanDto::name)
                .findFirst()
                .orElse(sanitizedGuid);

        String summary = success
                ? "Active power plan set to '" + planName + "'."
                : "Could not switch power plan: " + (res.stderr().isBlank() ? res.stdout() : res.stderr());

        historyService.record(
                OperationType.POWER_PLAN,
                success ? OperationStatus.SUCCESS : OperationStatus.FAILED,
                summary,
                0, 0, 0, 0.0, durationMs,
                "GUID=" + sanitizedGuid
        );

        return new PerformanceActionResult(
                "POWER_PLAN",
                success,
                summary,
                0, 0, 0,
                durationMs,
                res.stdout()
        );
    }
}
