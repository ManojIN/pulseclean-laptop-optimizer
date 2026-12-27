package com.laptopoptimizer;

import com.laptopoptimizer.service.cleanup.CleanupTargetRegistry;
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
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PerformanceAndTelemetryIntegrationTest {

    @TempDir
    static Path tempRoot;

    static Path isolatedUserTemp;

    @DynamicPropertySource
    static void overrideTargets(DynamicPropertyRegistry registry) throws Exception {
        isolatedUserTemp = Files.createDirectories(tempRoot.resolve("isolated-user-temp"));
        registry.add("optimizer.target-path-overrides." + CleanupTargetRegistry.USER_TEMP,
                () -> isolatedUserTemp.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void dashboardViewLoadsCleanly() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("PulseClean")))
                .andExpect(content().string(containsString("Not Compatible with Mobile Devices")));
    }

    @Test
    void telemetryEndpointReturnsSystemHealthMetrics() throws Exception {
        mockMvc.perform(get("/api/telemetry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthScore", greaterThan(0)))
                .andExpect(jsonPath("$.totalRamBytes", greaterThan(0L)))
                .andExpect(jsonPath("$.logicalCores", greaterThan(0)));
    }

    @Test
    void cleanupScanExecuteAndHistoryFlowWorksSafely() throws Exception {
        Path staleFile = Files.write(isolatedUserTemp.resolve("stale-cache.tmp"), new byte[4096]);
        Files.setLastModifiedTime(staleFile, FileTime.from(Instant.now().minus(72, ChronoUnit.HOURS)));

        mockMvc.perform(get("/api/cleanup/targets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(8)));

        mockMvc.perform(post("/api/cleanup/scan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetIds\":[\"USER_TEMP\"],\"minAgeHours\":24}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEligibleFiles").value(1))
                .andExpect(jsonPath("$.totalReclaimableBytes").value(4096));

        mockMvc.perform(post("/api/cleanup/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetIds\":[\"USER_TEMP\"],\"minAgeHours\":24,\"dryRun\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalDeletedFiles").value(1))
                .andExpect(jsonPath("$.totalReclaimedBytes").value(4096));

        assertFalse(Files.exists(staleFile));

        mockMvc.perform(get("/api/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalFilesDeleted").value(1))
                .andExpect(jsonPath("$.totalReclaimedBytes").value(4096));
    }

    @Test
    void validatesBadCleanupRequestAndBlocksSelfTermination() throws Exception {
        mockMvc.perform(post("/api/cleanup/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetIds\":[],\"minAgeHours\":24,\"dryRun\":false}"))
                .andExpect(status().isBadRequest());

        long selfPid = ProcessHandle.current().pid();
        mockMvc.perform(post("/api/performance/processes/" + selfPid + "/terminate"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Action Blocked"));
    }

    @Test
    void updatesAndPersistsAutomationPolicy() throws Exception {
        mockMvc.perform(put("/api/automation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"intervalMinutes\":120,\"minAgeHours\":48,\"targetIds\":[\"USER_TEMP\"],\"flushDnsOnSchedule\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.intervalMinutes").value(120))
                .andExpect(jsonPath("$.flushDnsOnSchedule").value(true));
    }
}
