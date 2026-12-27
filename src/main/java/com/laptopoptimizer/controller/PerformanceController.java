package com.laptopoptimizer.controller;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.PerformanceActionResult;
import com.laptopoptimizer.dto.PowerPlanDto;
import com.laptopoptimizer.dto.ProcessInfoDto;
import com.laptopoptimizer.dto.StartupAppDto;
import com.laptopoptimizer.dto.TurboBoostReport;
import com.laptopoptimizer.dto.TurboBoostRequest;
import com.laptopoptimizer.service.performance.PerformanceBoosterService;
import com.laptopoptimizer.service.performance.PowerPlanService;
import com.laptopoptimizer.service.performance.ProcessMonitorService;
import com.laptopoptimizer.service.performance.StartupAnalyzerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/performance")
public class PerformanceController {

    private final PerformanceBoosterService boosterService;
    private final ProcessMonitorService processMonitorService;
    private final StartupAnalyzerService startupAnalyzerService;
    private final PowerPlanService powerPlanService;
    private final OptimizerProperties properties;

    public PerformanceController(
            PerformanceBoosterService boosterService,
            ProcessMonitorService processMonitorService,
            StartupAnalyzerService startupAnalyzerService,
            PowerPlanService powerPlanService,
            OptimizerProperties properties
    ) {
        this.boosterService = boosterService;
        this.processMonitorService = processMonitorService;
        this.startupAnalyzerService = startupAnalyzerService;
        this.powerPlanService = powerPlanService;
        this.properties = properties;
    }

    @GetMapping("/processes")
    public List<ProcessInfoDto> listProcesses(
            @RequestParam(defaultValue = "memory") String sort,
            @RequestParam(defaultValue = "30") int limit
    ) {
        return processMonitorService.listTopProcesses(sort, limit);
    }

    @PostMapping("/processes/{pid}/terminate")
    public PerformanceActionResult terminateProcess(@PathVariable long pid) {
        guardDemoMode("terminating processes");
        return processMonitorService.terminateProcess(pid);
    }

    @GetMapping("/startup")
    public List<StartupAppDto> listStartupApps() {
        return startupAnalyzerService.listStartupApps();
    }

    @GetMapping("/power-plans")
    public List<PowerPlanDto> listPowerPlans() {
        return powerPlanService.listPowerPlans();
    }

    @PostMapping("/power-plans/activate")
    public PerformanceActionResult activatePowerPlan(@Valid @RequestBody PowerPlanRequest request) {
        guardDemoMode("switching power plans");
        return powerPlanService.activatePowerPlan(request.guid());
    }

    @PostMapping("/flush-dns")
    public PerformanceActionResult flushDns(@RequestParam(defaultValue = "false") boolean elevate) {
        guardDemoMode("flushing DNS cache");
        return boosterService.flushDns(elevate);
    }

    @PostMapping("/trim-memory")
    public PerformanceActionResult trimMemory() {
        guardDemoMode("trimming process memory");
        return boosterService.trimMemory();
    }

    @PostMapping("/boost")
    public TurboBoostReport runTurboBoost(@Valid @RequestBody TurboBoostRequest request) {
        guardDemoMode("running Turbo Boost");
        return boosterService.runTurboBoost(request);
    }

    private void guardDemoMode(String action) {
        if (properties.isDemoMode()) {
            throw new DemoModeException(
                    "Public demo mode is read-only — " + action + " is disabled. Run PulseClean locally on Windows for live system actions."
            );
        }
    }

    public record PowerPlanRequest(@NotBlank(message = "Power plan GUID is required") String guid) {
    }
}
