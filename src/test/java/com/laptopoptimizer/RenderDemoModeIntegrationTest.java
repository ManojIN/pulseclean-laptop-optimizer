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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "optimizer.demo-mode=true")
class RenderDemoModeIntegrationTest {

    @TempDir
    static Path tempRoot;

    static Path isolatedUserTemp;

    @DynamicPropertySource
    static void overrideTargets(DynamicPropertyRegistry registry) throws Exception {
        isolatedUserTemp = Files.createDirectories(tempRoot.resolve("demo-user-temp"));
        registry.add("optimizer.target-path-overrides." + CleanupTargetRegistry.USER_TEMP,
                () -> isolatedUserTemp.toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void blocksDestructiveEndpointsWhileAllowingReadOnlyOperations() throws Exception {
        mockMvc.perform(get("/api/telemetry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.demoMode").value(true));

        mockMvc.perform(post("/api/cleanup/scan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetIds\":[\"USER_TEMP\"],\"minAgeHours\":24}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/cleanup/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetIds\":[\"USER_TEMP\"],\"minAgeHours\":24,\"dryRun\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dryRun").value(true));

        mockMvc.perform(post("/api/cleanup/execute")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetIds\":[\"USER_TEMP\"],\"minAgeHours\":24,\"dryRun\":false}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Demo Mode (Read-Only)"));

        mockMvc.perform(post("/api/performance/flush-dns"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/performance/trim-memory"))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/history"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/automation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"intervalMinutes\":120,\"minAgeHours\":24,\"targetIds\":[\"USER_TEMP\"],\"flushDnsOnSchedule\":false}"))
                .andExpect(status().isForbidden());
    }
}
