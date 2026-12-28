package com.laptopoptimizer.controller;

import com.laptopoptimizer.dto.AnalysisScope;
import com.laptopoptimizer.dto.DiskAnalysisReport;
import com.laptopoptimizer.dto.DuplicateDeleteRequest;
import com.laptopoptimizer.dto.DuplicateDeleteResult;
import com.laptopoptimizer.dto.DuplicateScanReport;
import com.laptopoptimizer.dto.DuplicateScanRequest;
import com.laptopoptimizer.dto.InstalledAppDto;
import com.laptopoptimizer.dto.UninstallResultDto;
import com.laptopoptimizer.service.tools.DiskAnalyzerService;
import com.laptopoptimizer.service.tools.DuplicateFinderService;
import com.laptopoptimizer.service.tools.InstalledAppsService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/tools")
public class ToolsController {

    private final DiskAnalyzerService diskAnalyzerService;
    private final DuplicateFinderService duplicateFinderService;
    private final InstalledAppsService installedAppsService;

    public ToolsController(
            DiskAnalyzerService diskAnalyzerService,
            DuplicateFinderService duplicateFinderService,
            InstalledAppsService installedAppsService
    ) {
        this.diskAnalyzerService = diskAnalyzerService;
        this.duplicateFinderService = duplicateFinderService;
        this.installedAppsService = installedAppsService;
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

    @GetMapping("/apps")
    public List<InstalledAppDto> listInstalledApps(@RequestParam(defaultValue = "false") boolean refresh) {
        return installedAppsService.listInstalledApps(refresh);
    }

    @PostMapping("/apps/{id}/uninstall")
    public UninstallResultDto uninstallApp(@PathVariable String id) {
        return installedAppsService.uninstallApp(id);
    }
}
