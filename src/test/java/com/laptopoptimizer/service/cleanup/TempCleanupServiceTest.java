package com.laptopoptimizer.service.cleanup;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.CleanupReport;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TempCleanupServiceTest {

    @TempDir
    Path tempDir;

    private Path userTempRoot;
    private TempCleanupService cleanupService;
    private OptimizationHistoryService historyService;

    @BeforeEach
    void setUp() throws Exception {
        userTempRoot = Files.createDirectory(tempDir.resolve("user-temp"));
        OptimizerProperties props = new OptimizerProperties();
        props.setTargetPathOverrides(Map.of(CleanupTargetRegistry.USER_TEMP, userTempRoot.toString()));
        props.setScanSampleLimit(10);

        CleanupTargetRegistry registry = new CleanupTargetRegistry(props);
        CleanupSafetyValidator validator = new CleanupSafetyValidator();
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        when(executor.isWindows()).thenReturn(false);
        historyService = mock(OptimizationHistoryService.class);

        cleanupService = new TempCleanupService(registry, validator, executor, historyService, props);
    }

    @Test
    void scanAndAgeFilteredCleanupPreserveRecentFilesAndRootDir() throws Exception {
        Path nested = Files.createDirectory(userTempRoot.resolve("old-session"));
        Path oldFile = Files.write(nested.resolve("stale.tmp"), new byte[2048]);
        Path recentFile = Files.write(userTempRoot.resolve("active.tmp"), new byte[1024]);

        Files.setLastModifiedTime(oldFile, FileTime.from(Instant.now().minus(48, ChronoUnit.HOURS)));
        Files.setLastModifiedTime(recentFile, FileTime.from(Instant.now().minus(5, ChronoUnit.MINUTES)));

        CleanupReport scan = cleanupService.scanTargets(List.of(CleanupTargetRegistry.USER_TEMP), 24, false);
        assertEquals(1, scan.totalEligibleFiles());
        assertEquals(2048, scan.totalReclaimableBytes());
        assertTrue(Files.exists(oldFile));
        assertTrue(Files.exists(recentFile));

        CleanupReport dryRun = cleanupService.cleanTargets(List.of(CleanupTargetRegistry.USER_TEMP), 24, true);
        assertTrue(dryRun.dryRun());
        assertEquals(0, dryRun.totalDeletedFiles());
        assertTrue(Files.exists(oldFile));

        CleanupReport clean = cleanupService.cleanTargets(List.of(CleanupTargetRegistry.USER_TEMP), 24, false);
        assertFalse(clean.dryRun());
        assertEquals(1, clean.totalDeletedFiles());
        assertEquals(2048, clean.totalReclaimedBytes());
        assertFalse(Files.exists(oldFile));
        assertFalse(Files.exists(nested)); // empty nested dir cleaned
        assertTrue(Files.exists(recentFile)); // recent file kept
        assertTrue(Files.exists(userTempRoot)); // root folder itself preserved
    }

    @Test
    void rejectsUnknownTargetId() {
        assertThrows(IllegalArgumentException.class,
                () -> cleanupService.cleanTargets(List.of("ARBITRARY_C_DRIVE"), 24, false));
    }
}
