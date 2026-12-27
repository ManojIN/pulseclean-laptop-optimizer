package com.laptopoptimizer.controller;

import com.laptopoptimizer.dto.SystemTelemetrySnapshot;
import com.laptopoptimizer.service.telemetry.SystemTelemetryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/telemetry")
public class TelemetryController {

    private final SystemTelemetryService telemetryService;

    public TelemetryController(SystemTelemetryService telemetryService) {
        this.telemetryService = telemetryService;
    }

    @GetMapping
    public SystemTelemetrySnapshot getSnapshot() {
        return telemetryService.captureSnapshot();
    }
}
