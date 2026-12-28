package com.laptopoptimizer.service.tools;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.AnalysisScope;
import com.laptopoptimizer.dto.DuplicateDeleteRequest;
import com.laptopoptimizer.dto.DuplicateDeleteResult;
import com.laptopoptimizer.dto.DuplicateScanReport;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class DuplicateFinderServiceTest {

    @TempDir
    Path tempDir;

    private Path scopeRoot;
    private Path outsideFile;
    private DuplicateFinderService duplicateService;

    @BeforeEach
    void setUp() throws Exception {
        scopeRoot = Files.createDirectory(tempDir.resolve("dup-scope"));
        outsideFile = Files.write(tempDir.resolve("outside.bin"), new byte[4096]);
        OptimizerProperties props = new OptimizerProperties();
        props.setTargetPathOverrides(Map.of("SCOPE_DOCUMENTS", scopeRoot.toString()));
        duplicateService = new DuplicateFinderService(new AnalysisScopeResolver(props), mock(OptimizationHistoryService.class));
    }

    @Test
    void detectsExactDuplicatesAndAlwaysKeepsAtLeastOneCopy() throws Exception {
        byte[] dupPayload = new byte[4096];
        Arrays.fill(dupPayload, (byte) 42);
        byte[] differentSameSize = new byte[4096];
        Arrays.fill(differentSameSize, (byte) 99);

        Path copyA = Files.write(scopeRoot.resolve("copy-a.bin"), dupPayload);
        Path sub = Files.createDirectory(scopeRoot.resolve("sub"));
        Path copyB = Files.write(sub.resolve("copy-b.bin"), dupPayload);
        Path uniqueSameSize = Files.write(scopeRoot.resolve("unique.bin"), differentSameSize);
        Files.write(scopeRoot.resolve("empty.bin"), new byte[0]);

        DuplicateScanReport report = duplicateService.scan(AnalysisScope.DOCUMENTS, 1024L);

        assertEquals(1, report.duplicateGroupsCount());
        assertEquals(1, report.duplicateFilesCount());
        assertEquals(4096L, report.wastedBytes());
        assertEquals(2, report.groups().get(0).files().size());

        // Attempt to delete BOTH identical copies + a unique file + a path outside scope
        DuplicateDeleteResult result = duplicateService.deleteDuplicates(
                new DuplicateDeleteRequest(
                        AnalysisScope.DOCUMENTS,
                        List.of(copyA.toString(), copyB.toString(), uniqueSameSize.toString(), outsideFile.toString())
                )
        );

        assertEquals(1, result.deletedCount());
        assertEquals(3, result.skippedCount());
        assertEquals(4096L, result.reclaimedBytes());

        // Exactly one of the identical copies MUST survive
        boolean aExists = Files.exists(copyA);
        boolean bExists = Files.exists(copyB);
        assertTrue(aExists ^ bExists, "Exactly one duplicate copy must be preserved");
        assertTrue(Files.exists(uniqueSameSize), "Unique file must never be deleted");
        assertTrue(Files.exists(outsideFile), "Outside-scope file must never be deleted");
        assertFalse(aExists && bExists);
    }
}
