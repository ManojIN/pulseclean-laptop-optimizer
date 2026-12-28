package com.laptopoptimizer.controller;

import com.laptopoptimizer.dto.AnalysisScope;
import com.laptopoptimizer.dto.DiskAnalysisReport;
import com.laptopoptimizer.dto.DuplicateDeleteRequest;
import com.laptopoptimizer.dto.DuplicateDeleteResult;
import com.laptopoptimizer.dto.DuplicateScanReport;
import com.laptopoptimizer.dto.DuplicateScanRequest;
import com.laptopoptimizer.service.tools.DiskAnalyzerService;
import com.laptopoptimizer.service.tools.DuplicateFinderService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tools")
public class ToolsController {

    private final DiskAnalyzerService diskAnalyzerService;
    private final DuplicateFinderService duplicateFinderService;

    public ToolsController(DiskAnalyzerService diskAnalyzerService, DuplicateFinderService duplicateFinderService) {
        this.diskAnalyzerService = diskAnalyzerService;
        this.duplicateFinderService = duplicateFinderService;
    }

    @GetMapping("/disk-analyzer")
    public DiskAnalysisReport analyzeDisk(@RequestParam(defaultValue = "DOWNLOADS") AnalysisScope scope) {
        return diskAnalyzerService.analyze(scope);
    }

    @PostMapping("/duplicates/scan")
    public DuplicateScanReport scanDuplicates(@Valid @RequestBody DuplicateScanRequest request) {
        return duplicateFinderService.scan(request.scope(), request.minSizeBytes());
    }

    @PostMapping("/duplicates/delete")
    public DuplicateDeleteResult deleteDuplicates(@Valid @RequestBody DuplicateDeleteRequest request) {
        return duplicateFinderService.deleteDuplicates(request);
    }
}
