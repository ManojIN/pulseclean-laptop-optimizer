package com.laptopoptimizer.service.tools;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.AnalysisScope;
import com.laptopoptimizer.dto.DiskAnalysisReport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiskAnalyzerServiceTest {

    @TempDir
    Path tempDir;

    private Path scopeRoot;
    private DiskAnalyzerService analyzerService;

    @BeforeEach
    void setUp() throws Exception {
        scopeRoot = Files.createDirectory(tempDir.resolve("downloads-test"));
        OptimizerProperties props = new OptimizerProperties();
        props.setTargetPathOverrides(Map.of("SCOPE_DOWNLOADS", scopeRoot.toString()));
        analyzerService = new DiskAnalyzerService(new AnalysisScopeResolver(props));
    }

    @Test
    void aggregatesCategoriesAndOrdersLargestFiles() throws Exception {
        Files.write(scopeRoot.resolve("movie.mp4"), new byte[8192]);
        Files.write(scopeRoot.resolve("installer.exe"), new byte[4096]);
        Path nested = Files.createDirectory(scopeRoot.resolve("docs"));
        Files.write(nested.resolve("guide.pdf"), new byte[2048]);
        Files.write(nested.resolve("photo.png"), new byte[1024]);
        Files.write(nested.resolve("notes.tmp"), new byte[512]);
        // Skipped sensitive directory content
        Path gitDir = Files.createDirectory(scopeRoot.resolve(".git"));
        Files.write(gitDir.resolve("pack.bin"), new byte[16384]);

        DiskAnalysisReport report = analyzerService.analyze(AnalysisScope.DOWNLOADS);

        assertEquals(5L, report.totalFiles());
        assertEquals(8192L + 4096L + 2048L + 1024L + 512L, report.totalBytes());
        assertFalse(report.truncated());
        assertEquals("Videos", report.categories().get(0).name());
        assertEquals("movie.mp4", report.largestFiles().get(0).fileName());
        assertEquals(8192L, report.largestFiles().get(0).sizeBytes());
        assertEquals("installer.exe", report.largestFiles().get(1).fileName());
        assertTrue(report.largestFiles().stream().noneMatch(f -> f.fileName().equals("pack.bin")));
    }

    @Test
    void returnsEmptyReportWhenScopeFolderMissing() {
        OptimizerProperties props = new OptimizerProperties();
        props.setTargetPathOverrides(Map.of("SCOPE_DOWNLOADS", tempDir.resolve("does-not-exist").toString()));
        DiskAnalyzerService service = new DiskAnalyzerService(new AnalysisScopeResolver(props));

        DiskAnalysisReport report = service.analyze(AnalysisScope.DOWNLOADS);
        assertEquals(0L, report.totalFiles());
        assertEquals(0L, report.totalBytes());
        assertTrue(report.categories().isEmpty());
        assertTrue(report.largestFiles().isEmpty());
    }
}
