package com.laptopoptimizer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "optimizer.auth-enabled=true",
        "optimizer.admin-username=admin",
        "optimizer.admin-password=test-secret-pw"
})
class SecurityAuthEnabledIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void protectsTelemetryWhileKeepingActuatorHealthPublic() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/telemetry"))
                .andExpect(status().isUnauthorized());

        String basic = "Basic " + Base64.getEncoder()
                .encodeToString("admin:test-secret-pw".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(get("/api/telemetry").header("Authorization", basic))
                .andExpect(status().isOk());
    }
}
