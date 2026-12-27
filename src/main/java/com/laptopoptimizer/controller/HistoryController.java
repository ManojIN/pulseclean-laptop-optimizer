package com.laptopoptimizer.controller;

import com.laptopoptimizer.dto.AutomationPolicyDto;
import com.laptopoptimizer.dto.HistoryOverviewDto;
import com.laptopoptimizer.service.automation.ScheduledMaintenanceService;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HistoryController {

    private final OptimizationHistoryService historyService;
    private final ScheduledMaintenanceService maintenanceService;

    public HistoryController(
            OptimizationHistoryService historyService,
            ScheduledMaintenanceService maintenanceService
    ) {
        this.historyService = historyService;
        this.maintenanceService = maintenanceService;
    }

    @GetMapping("/api/history")
    public HistoryOverviewDto getHistory() {
        return historyService.getOverview();
    }

    @DeleteMapping("/api/history")
    public Map<String, String> clearHistory() {
        historyService.clearAll();
        return Map.of("status", "cleared");
    }

    @GetMapping("/api/automation")
    public AutomationPolicyDto getAutomationPolicy() {
        return maintenanceService.getPolicy();
    }

    @PutMapping("/api/automation")
    public AutomationPolicyDto updateAutomationPolicy(@Valid @RequestBody AutomationPolicyDto request) {
        return maintenanceService.updatePolicy(request);
    }
}
