package com.laptopoptimizer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "optimizer.portal-mode=true")
class PortalModeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void rendersCloudDownloadPortalWithBrowserSpecsWhenPortalModeEnabled() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-portal-mode=\"true\"")))
                .andExpect(content().string(containsString("Your Device Snapshot")))
                .andExpect(content().string(containsString("PulseClean-Windows-x64.zip")));
    }
}
