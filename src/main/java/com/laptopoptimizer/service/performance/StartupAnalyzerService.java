package com.laptopoptimizer.service.performance;

import com.laptopoptimizer.dto.StartupAppDto;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Analyzes startup programs across Windows (Win32_StartupCommand), macOS (~/Library/LaunchAgents),
 * and Linux (~/.config/autostart) with impact classifications and tuning advice.
 */
@Service
public class StartupAnalyzerService {

    private static final Set<String> HIGH_IMPACT_KEYWORDS = Set.of(
            "steam", "onedrive", "teams", "discord", "spotify", "adobe", "epicgames",
            "utorrent", "utweb", "chrome", "msedge", "edge", "docker", "toolbox", "dropbox"
    );

    private static final Set<String> LOW_IMPACT_ESSENTIALS = Set.of(
            "securityhealth", "defender", "realtek", "rtkaud", "amd", "nvidia", "intel", "igfx", "synaptics", "apple"
    );

    private final WindowsCommandExecutor commandExecutor;
    private final ObjectMapper objectMapper;

    public StartupAnalyzerService(WindowsCommandExecutor commandExecutor, ObjectMapper objectMapper) {
        this.commandExecutor = commandExecutor;
        this.objectMapper = objectMapper;
    }

    public List<StartupAppDto> listStartupApps() {
        if (commandExecutor.isWindows()) {
            return listWindowsStartupApps();
        }
        if (commandExecutor.isMac()) {
            return listMacLaunchAgents();
        }
        if (commandExecutor.isLinux()) {
            return listLinuxAutostartEntries();
        }
        return List.of();
    }

    private List<StartupAppDto> listWindowsStartupApps() {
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
                    apps.add(buildStartupDto(
                            node.path("name").asString("Startup Item"),
                            node.path("command").asString(""),
                            node.path("location").asString("Registry"),
                            "Review in Windows Task Manager > Startup apps if you rarely use this at sign-in."
                    ));
                }
            } else if (root.isObject()) {
                apps.add(buildStartupDto(
                        root.path("name").asString("Startup Item"),
                        root.path("command").asString(""),
                        root.path("location").asString("Registry"),
                        "Review in Windows Task Manager > Startup apps if you rarely use this at sign-in."
                ));
            }
        } catch (Exception ignored) {
        }
        return apps;
    }

    private List<StartupAppDto> listMacLaunchAgents() {
        List<StartupAppDto> apps = new ArrayList<>();
        Path launchAgents = Path.of(System.getProperty("user.home", "."), "Library", "LaunchAgents");
        if (!Files.isDirectory(launchAgents) || !Files.isReadable(launchAgents)) {
            return apps;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(launchAgents, "*.plist")) {
            for (Path plist : stream) {
                String name = plist.getFileName().toString().replaceFirst("\\.plist$", "");
                apps.add(buildStartupDto(
                        name,
                        plist.toString(),
                        "~/Library/LaunchAgents",
                        "Review in macOS System Settings > General > Login Items."
                ));
            }
        } catch (IOException ignored) {
        }
        return apps;
    }

    private List<StartupAppDto> listLinuxAutostartEntries() {
        List<StartupAppDto> apps = new ArrayList<>();
        String xdgConfig = System.getenv("XDG_CONFIG_HOME");
        Path autostart = (xdgConfig != null && !xdgConfig.isBlank())
                ? Path.of(xdgConfig, "autostart")
                : Path.of(System.getProperty("user.home", "."), ".config", "autostart");
        if (!Files.isDirectory(autostart) || !Files.isReadable(autostart)) {
            return apps;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(autostart, "*.desktop")) {
            for (Path file : stream) {
                String name = file.getFileName().toString().replaceFirst("\\.desktop$", "");
                String command = file.toString();
                try {
                    for (String line : Files.readAllLines(file)) {
                        if (line.startsWith("Name=") && line.length() > 5) {
                            name = line.substring(5).trim();
                        } else if (line.startsWith("Exec=") && line.length() > 5) {
                            command = line.substring(5).trim();
                        }
                    }
                } catch (IOException ignored) {
                }
                apps.add(buildStartupDto(
                        name,
                        command,
                        "~/.config/autostart",
                        "Review in your desktop environment's Startup Applications settings."
                ));
            }
        } catch (IOException ignored) {
        }
        return apps;
    }

    private StartupAppDto buildStartupDto(String name, String command, String location, String defaultAdvice) {
        String combined = (name + " " + command).toLowerCase(Locale.ROOT);
        String impact = "MEDIUM";
        String advice = defaultAdvice;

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
