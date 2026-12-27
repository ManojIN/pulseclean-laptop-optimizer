package com.laptopoptimizer.controller;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.CleanupExecuteRequest;
import com.laptopoptimizer.dto.CleanupReport;
import com.laptopoptimizer.dto.CleanupScanRequest;
import com.laptopoptimizer.dto.CleanupTargetInfo;
import com.laptopoptimizer.service.cleanup.TempCleanupService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/cleanup")
public class CleanupController {

    private final TempCleanupService cleanupService;
    private final OptimizerProperties properties;

    public CleanupController(TempCleanupService cleanupService, OptimizerProperties properties) {
        this.cleanupService = cleanupService;
        this.properties = properties;
    }

    @GetMapping("/targets")
    public List<CleanupTargetInfo> listTargets() {
        return cleanupService.listTargets();
    }

    @PostMapping("/scan")
    public CleanupReport scan(@Valid @RequestBody(required = false) CleanupScanRequest request) {
        List<String> targetIds = request != null ? request.targetIds() : null;
        int minAgeHours = request != null ? request.minAgeHours() : properties.getDefaultMinAgeHours();
        return cleanupService.scanTargets(targetIds, minAgeHours, true);
    }

    @PostMapping("/execute")
    public CleanupReport execute(@Valid @RequestBody CleanupExecuteRequest request) {
        if (properties.isDemoMode() && !request.dryRun()) {
            throw new DemoModeException(
                    "Public demo mode is read-only — enable Dry-Run Simulation Only or run PulseClean locally on Windows to clean files."
            );
        }
        return cleanupService.cleanTargets(request.targetIds(), request.minAgeHours(), request.dryRun());
    }
}
