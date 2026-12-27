package com.laptopoptimizer.service.performance;

import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.CleanupReport;
import com.laptopoptimizer.dto.PerformanceActionResult;
import com.laptopoptimizer.dto.StartupAppDto;
import com.laptopoptimizer.dto.TurboBoostReport;
import com.laptopoptimizer.dto.TurboBoostRequest;
import com.laptopoptimizer.service.cleanup.CleanupTargetRegistry;
import com.laptopoptimizer.service.cleanup.TempCleanupService;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import com.laptopoptimizer.service.telemetry.SystemTelemetryService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PerformanceBoosterServiceTest {

    @Test
    void turboBoostAggregatesCleanupDnsAndMemoryActions() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(true);
        when(executor.execute(List.of("ipconfig", "/flushdns")))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, "Successfully flushed the DNS Resolver Cache.", "", false));
        when(executor.executePowerShell(any()))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, "TRIMMED=12", "", false));

        SystemTelemetryService telemetry = mock(SystemTelemetryService.class);
        when(telemetry.getFreeRamMb()).thenReturn(1500.0, 1500.0, 1740.0, 1740.0);

        TempCleanupService cleanup = mock(TempCleanupService.class);
        when(cleanup.cleanTargets(anyList(), anyInt(), anyBoolean(), any(OperationType.class)))
                .thenReturn(new CleanupReport(false, Instant.now(), 24, 18, 5, 5, 0,
                        10_240L, 10_240L, List.of(), List.of(), "Cleaned 5 files"));

        CleanupTargetRegistry registry = mock(CleanupTargetRegistry.class);
        when(registry.getDefaultSelectedIds()).thenReturn(List.of(CleanupTargetRegistry.USER_TEMP));

        PowerPlanService powerPlanService = mock(PowerPlanService.class);
        OptimizationHistoryService historyService = mock(OptimizationHistoryService.class);

        PerformanceBoosterService booster = new PerformanceBoosterService(
                executor, telemetry, cleanup, registry, powerPlanService, historyService);

        TurboBoostReport report = booster.runTurboBoost(
                new TurboBoostRequest(List.of(CleanupTargetRegistry.USER_TEMP), 24, true, true, true, null)
        );

        assertTrue(report.overallSuccess());
        assertTrue(report.dnsFlushed());
        assertEquals(10_240L, report.diskReclaimedBytes());
        assertEquals(5, report.filesDeleted());
        assertEquals(240.0, report.memoryFreedMb());
        assertEquals(3, report.actions().size());
    }

    @Test
    void startupAnalyzerClassifiesImpactFromJson() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(true);
        when(executor.executePowerShell(any())).thenReturn(new WindowsCommandExecutor.CommandResult(
                0,
                "[{\"name\":\"Steam\",\"command\":\"C:\\\\Steam\\\\steam.exe\",\"location\":\"HKCU\"}," +
                "{\"name\":\"SecurityHealth\",\"command\":\"SecurityHealthSystray.exe\",\"location\":\"HKLM\"}]",
                "",
                false
        ));

        StartupAnalyzerService analyzer = new StartupAnalyzerService(executor, new ObjectMapper());
        List<StartupAppDto> apps = analyzer.listStartupApps();

        assertEquals(2, apps.size());
        assertEquals("HIGH", apps.get(0).impactLevel());
        assertEquals("LOW", apps.get(1).impactLevel());
    }

    @Test
    void powerPlanRejectsInvalidGuidFormat() {
        PowerPlanService planService = new PowerPlanService(
                mock(WindowsCommandExecutor.class),
                mock(SystemTelemetryService.class),
                mock(OptimizationHistoryService.class)
        );
        assertThrows(IllegalArgumentException.class, () -> planService.activatePowerPlan("not-a-guid && calc"));
    }

    @Test
    void flushDnsReturnsSuccessWhenIpconfigSucceeds() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(true);
        when(executor.execute(List.of("ipconfig", "/flushdns")))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, "Successfully flushed", "", false));

        PerformanceBoosterService booster = new PerformanceBoosterService(
                executor,
                mock(SystemTelemetryService.class),
                mock(TempCleanupService.class),
                mock(CleanupTargetRegistry.class),
                mock(PowerPlanService.class),
                mock(OptimizationHistoryService.class)
        );

        PerformanceActionResult res = booster.flushDns();
        assertTrue(res.success());
        assertFalse(res.requiresElevation());
    }

    @Test
    void flushDnsReturnsRequiresElevationWhenNotPrompted() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(true);
        when(executor.execute(List.of("ipconfig", "/flushdns")))
                .thenReturn(new WindowsCommandExecutor.CommandResult(1, "The requested operation requires elevation.", "", false));

        PerformanceBoosterService booster = new PerformanceBoosterService(
                executor,
                mock(SystemTelemetryService.class),
                mock(TempCleanupService.class),
                mock(CleanupTargetRegistry.class),
                mock(PowerPlanService.class),
                mock(OptimizationHistoryService.class)
        );

        PerformanceActionResult res = booster.flushDns(false);
        assertFalse(res.success());
        assertTrue(res.requiresElevation());
        verify(executor, never()).executePowerShell(any(), anyInt());
    }

    @Test
    void flushDnsWithElevationInvokesUacStartProcessAndSucceeds() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(true);
        when(executor.execute(List.of("ipconfig", "/flushdns")))
                .thenReturn(new WindowsCommandExecutor.CommandResult(1, "The requested operation requires elevation.", "", false));
        when(executor.executePowerShell(any(), anyInt()))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, "UAC_FLUSH_OK", "", false));

        PerformanceBoosterService booster = new PerformanceBoosterService(
                executor,
                mock(SystemTelemetryService.class),
                mock(TempCleanupService.class),
                mock(CleanupTargetRegistry.class),
                mock(PowerPlanService.class),
                mock(OptimizationHistoryService.class)
        );

        PerformanceActionResult res = booster.flushDns(true);
        assertTrue(res.success());
        assertFalse(res.requiresElevation());
        verify(executor).executePowerShell(any(), anyInt());
    }

    @Test
    void flushDnsUsesDscacheutilOnMac() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(false);
        when(executor.isMac()).thenReturn(true);
        when(executor.execute(List.of("dscacheutil", "-flushcache")))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, "", "", false));

        PerformanceBoosterService booster = new PerformanceBoosterService(
                executor, mock(SystemTelemetryService.class), mock(TempCleanupService.class),
                mock(CleanupTargetRegistry.class), mock(PowerPlanService.class), mock(OptimizationHistoryService.class)
        );

        PerformanceActionResult res = booster.flushDns();
        assertTrue(res.success());
        verify(executor).execute(List.of("dscacheutil", "-flushcache"));
    }

    @Test
    void flushDnsUsesResolvectlOnLinux() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(false);
        when(executor.isMac()).thenReturn(false);
        when(executor.isLinux()).thenReturn(true);
        when(executor.execute(List.of("resolvectl", "flush-caches")))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, "", "", false));

        PerformanceBoosterService booster = new PerformanceBoosterService(
                executor, mock(SystemTelemetryService.class), mock(TempCleanupService.class),
                mock(CleanupTargetRegistry.class), mock(PowerPlanService.class), mock(OptimizationHistoryService.class)
        );

        PerformanceActionResult res = booster.flushDns();
        assertTrue(res.success());
        verify(executor).execute(List.of("resolvectl", "flush-caches"));
    }
}
