package com.laptopoptimizer.service.performance;

import com.laptopoptimizer.dto.StartupAppDto;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Analyzes Windows startup programs and provides impact classifications and tuning advice.
 */
@Service
public class StartupAnalyzerService {

    private static final Set<String> HIGH_IMPACT_KEYWORDS = Set.of(
            "steam", "onedrive", "teams", "discord", "spotify", "adobe", "epicgames",
            "utorrent", "utweb", "chrome", "msedge", "edge", "docker", "toolbox", "dropbox"
    );

    private static final Set<String> LOW_IMPACT_ESSENTIALS = Set.of(
            "securityhealth", "defender", "realtek", "rtkaud", "amd", "nvidia", "intel", "igfx", "synaptics"
    );

    private final WindowsCommandExecutor commandExecutor;
    private final ObjectMapper objectMapper;

    public StartupAnalyzerService(WindowsCommandExecutor commandExecutor, ObjectMapper objectMapper) {
        this.commandExecutor = commandExecutor;
        this.objectMapper = objectMapper;
    }

    public List<StartupAppDto> listStartupApps() {
        if (!commandExecutor.isWindows()) {
            return List.of();
        }

        String script =
                "$items = @(Get-CimInstance Win32_StartupCommand -ErrorAction SilentlyContinue | " +
                "Select-Object @{N='name';E={$_.Name}}, @{N='command';E={$_.Command}}, @{N='location';E={$_.Location}}); " +
                "$items | ConvertTo-Json -Depth 2";

        WindowsCommandExecutor.CommandResult res = commandExecutor.executePowerShell(script);
        if (!res.isSuccess() || res.stdout().isBlank()) {
            return List.of();
        }

        List<StartupAppDto> apps = new ArrayList<>();
        try {
            JsonNode root = objectMapper.readTree(res.stdout());
            if (root.isArray()) {
                for (JsonNode node : root) {
                    apps.add(toStartupDto(node));
                }
            } else if (root.isObject()) {
                apps.add(toStartupDto(root));
            }
        } catch (Exception ignored) {
        }
        return apps;
    }

    private StartupAppDto toStartupDto(JsonNode node) {
        String name = node.path("name").asString("Startup Item");
        String command = node.path("command").asString("");
        String location = node.path("location").asString("Registry");
        String combined = (name + " " + command).toLowerCase(Locale.ROOT);

        String impact = "MEDIUM";
        String advice = "Review in Windows Task Manager > Startup apps if you rarely use this at sign-in.";

        if (containsAny(combined, LOW_IMPACT_ESSENTIALS)) {
            impact = "LOW";
            advice = "Security or hardware driver component — keep enabled.";
        } else if (containsAny(combined, HIGH_IMPACT_KEYWORDS)) {
            impact = "HIGH";
            advice = "Heavy launcher or sync client — disabling auto-start speeds up laptop boot and frees RAM.";
        }

        return new StartupAppDto(name, command, location, impact, advice);
    }

    private boolean containsAny(String text, Set<String> keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }
}
