package com.laptopoptimizer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ToolsControllerIntegrationTest {

    @TempDir
    static Path tempRoot;

    static Path isolatedDownloads;

    @DynamicPropertySource
    static void overrideScopes(DynamicPropertyRegistry registry) throws Exception {
        isolatedDownloads = Files.createDirectories(tempRoot.resolve("isolated-downloads"));
        registry.add("optimizer.target-path-overrides.SCOPE_DOWNLOADS", () -> isolatedDownloads.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void dashboardRendersAllCCleanerSidebarViews() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Health Check")))
                .andExpect(content().string(containsString("Custom Clean")))
                .andExpect(content().string(containsString("Uninstall")))
                .andExpect(content().string(containsString("Disk Analyzer")))
                .andExpect(content().string(containsString("Duplicate Finder")))
                .andExpect(content().string(containsString("Options &amp; History")))
                .andExpect(content().string(containsString("Not Compatible with Mobile Devices")));
    }

    @Test
    void uninstallRejectsUnknownAppIdSafely() throws Exception {
        mockMvc.perform(post("/api/tools/apps/does-not-exist/uninstall"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void diskAnalyzerAndDuplicateFinderEndpointsWork() throws Exception {
        byte[] contentBytes = new byte[2048];
        Arrays.fill(contentBytes, (byte) 7);
        Files.write(isolatedDownloads.resolve("a.zip"), contentBytes);
        Files.write(isolatedDownloads.resolve("b.zip"), contentBytes);

        mockMvc.perform(get("/api/tools/disk-analyzer?scope=DOWNLOADS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalFiles").value(2))
                .andExpect(jsonPath("$.totalBytes").value(4096))
                .andExpect(jsonPath("$.categories[0].name").value("Archives & Installers"));

        mockMvc.perform(post("/api/tools/duplicates/scan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"DOWNLOADS\",\"minSizeBytes\":1024}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.duplicateGroupsCount").value(1))
                .andExpect(jsonPath("$.duplicateFilesCount").value(1))
                .andExpect(jsonPath("$.wastedBytes").value(2048));
    }

    @Test
    void rejectsInvalidDuplicateScanMinSize() throws Exception {
        mockMvc.perform(post("/api/tools/duplicates/scan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"DOWNLOADS\",\"minSizeBytes\":10}"))
                .andExpect(status().isBadRequest());
    }
}
