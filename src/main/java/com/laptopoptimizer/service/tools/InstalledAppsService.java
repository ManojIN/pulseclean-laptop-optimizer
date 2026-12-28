package com.laptopoptimizer.service.tools;

import com.laptopoptimizer.domain.OperationStatus;
import com.laptopoptimizer.domain.OperationType;
import com.laptopoptimizer.dto.InstalledAppDto;
import com.laptopoptimizer.dto.UninstallResultDto;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Discovers installed applications safely across Windows (Uninstall registry hives),
 * macOS (/Applications bundles), and Linux (.desktop entries), and launches native
 * interactive uninstallers strictly through server-side cached allowlisted IDs.
 */
@Service
public class InstalledAppsService {

    private static final Pattern MSI_GUID_PATTERN = Pattern.compile(
            "(\\{[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}\\})"
    );
    private static final Pattern DANGEROUS_SHELL_CHARS = Pattern.compile("[&|;`$<>\\r\\n]");
    private static final Set<String> BLOCKED_EXECUTABLES = Set.of(
            "cmd.exe", "powershell.exe", "pwsh.exe", "wscript.exe", "cscript.exe", "mshta.exe", "rundll32.exe"
    );

    private final WindowsCommandExecutor commandExecutor;
    private final OptimizationHistoryService historyService;
    private final ObjectMapper objectMapper;
    private final Predicate<Path> regularFileChecker;
    private final Map<String, CachedApp> appCache = new ConcurrentHashMap<>();

    @Autowired
    public InstalledAppsService(
            WindowsCommandExecutor commandExecutor,
            OptimizationHistoryService historyService,
            ObjectMapper objectMapper
    ) {
        this(commandExecutor, historyService, objectMapper, Files::isRegularFile);
    }

    InstalledAppsService(
            WindowsCommandExecutor commandExecutor,
            OptimizationHistoryService historyService,
            ObjectMapper objectMapper,
            Predicate<Path> regularFileChecker
    ) {
        this.commandExecutor = commandExecutor;
        this.historyService = historyService;
        this.objectMapper = objectMapper;
        this.regularFileChecker = regularFileChecker;
    }

    public List<InstalledAppDto> listInstalledApps(boolean forceRefresh) {
        if (!forceRefresh && !appCache.isEmpty()) {
            return sortedDtos();
        }
        List<CachedApp> discovered;
        if (commandExecutor.isWindows()) {
            discovered = discoverWindowsApps();
        } else if (commandExecutor.isMac()) {
            discovered = discoverMacApps();
        } else if (commandExecutor.isLinux()) {
            discovered = discoverLinuxApps();
        } else {
            discovered = List.of();
        }

        appCache.clear();
        for (CachedApp app : discovered) {
            appCache.put(app.dto().id(), app);
        }
        return sortedDtos();
    }

    public UninstallResultDto uninstallApp(String appId) {
        long startNanos = System.nanoTime();
        if (appId == null || appId.isBlank()) {
            throw new IllegalArgumentException("Application ID is required.");
        }
        CachedApp entry = appCache.get(appId);
        if (entry == null) {
            listInstalledApps(true);
            entry = appCache.get(appId);
        }
        if (entry == null) {
            throw new IllegalArgumentException("Application entry was not found. Please refresh the installed apps list.");
        }

        InstalledAppDto dto = entry.dto();
        if (!dto.uninstallSupported()) {
            throw new IllegalStateException(dto.note() != null ? dto.note() : "This application cannot be uninstalled from PulseClean.");
        }
        if (!commandExecutor.isWindows()) {
            throw new IllegalStateException("Interactive uninstall launching is supported on Windows hosts. " + dto.note());
        }

        ParsedCommand parsed = parseWindowsUninstallCommand(entry.uninstallCommand(), regularFileChecker);
        if (parsed == null) {
            throw new IllegalStateException("Uninstaller command for " + dto.name() + " could not be validated safely.");
        }

        String psFilePath = psQuote(parsed.executable());
        String psArgs = parsed.arguments().isBlank() ? "" : " -ArgumentList " + psQuote(parsed.arguments());
        String psVerb = entry.requiresElevation() ? " -Verb RunAs" : "";
        String script =
                "try { " +
                "Start-Process -FilePath " + psFilePath + psArgs + psVerb + " -ErrorAction Stop | Out-Null; " +
                "Write-Output 'LAUNCHED' " +
                "} catch { " +
                "$m = $_.Exception.Message; " +
                "if ($m -match 'canceled by the user|cancelled by the user') { Write-Output 'CANCELLED' } " +
                "else { Write-Output ('ERR:' + $m) } " +
                "}";

        WindowsCommandExecutor.CommandResult res = commandExecutor.executePowerShell(script, 25);
        long durationMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        String out = (res.stdout() == null ? "" : res.stdout()).trim();

        if (out.contains("LAUNCHED")) {
            String msg = "Launched native uninstaller for " + dto.name() + ". Complete the wizard, then click Refresh List.";
            historyService.record(
                    OperationType.UNINSTALL,
                    OperationStatus.SUCCESS,
                    msg,
                    0L, 0L, 0L, 0.0, durationMs,
                    dto.source() + " • " + parsed.executable()
            );
            return new UninstallResultDto(true, dto.name(), msg, true);
        }
        if (out.contains("CANCELLED")) {
            String msg = "Administrator approval was cancelled for " + dto.name() + ".";
            historyService.record(
                    OperationType.UNINSTALL,
                    OperationStatus.PARTIAL,
                    msg,
                    0L, 0L, 0L, 0.0, durationMs,
                    "UAC prompt cancelled"
            );
            return new UninstallResultDto(false, dto.name(), msg, false);
        }

        String err = out.startsWith("ERR:") ? out.substring(4).trim() : firstNonBlank(res.stderr(), "Failed to launch uninstaller.");
        String msg = "Could not launch uninstaller for " + dto.name() + ": " + err;
        historyService.record(
                OperationType.UNINSTALL,
                OperationStatus.FAILED,
                msg,
                0L, 0L, 0L, 0.0, durationMs,
                err
        );
        return new UninstallResultDto(false, dto.name(), msg, false);
    }

    static ParsedCommand parseWindowsUninstallCommand(String rawCommand, Predicate<Path> fileExists) {
        if (rawCommand == null || rawCommand.isBlank()) {
            return null;
        }
        String trimmed = rawCommand.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);

        // 1. Safe MSI normalization: always convert /I or /X {GUID} to interactive msiexec.exe /x {GUID}
        if (lower.contains("msiexec")) {
            Matcher matcher = MSI_GUID_PATTERN.matcher(trimmed);
            if (matcher.find()) {
                return new ParsedCommand("msiexec.exe", "/x " + matcher.group(1));
            }
            return null;
        }

        String exe;
        String args = "";

        if (trimmed.startsWith("\"")) {
            int close = trimmed.indexOf('"', 1);
            if (close <= 1) {
                return null;
            }
            exe = trimmed.substring(1, close).trim();
            args = trimmed.substring(close + 1).trim();
        } else {
            int exeIdx = lower.indexOf(".exe");
            if (exeIdx <= 0) {
                return null;
            }
            int endIdx = exeIdx + 4;
            if (endIdx < trimmed.length() && !Character.isWhitespace(trimmed.charAt(endIdx))) {
                return null;
            }
            exe = trimmed.substring(0, endIdx).trim();
            args = endIdx < trimmed.length() ? trimmed.substring(endIdx).trim() : "";
        }

        if (exe.isBlank() || DANGEROUS_SHELL_CHARS.matcher(exe).find() || DANGEROUS_SHELL_CHARS.matcher(args).find()) {
            return null;
        }

        Path exePath;
        try {
            exePath = Path.of(exe).toAbsolutePath().normalize();
        } catch (Exception ex) {
            return null;
        }
        String fileName = exePath.getFileName() != null ? exePath.getFileName().toString().toLowerCase(Locale.ROOT) : "";
        if (!fileName.endsWith(".exe") || BLOCKED_EXECUTABLES.contains(fileName)) {
            return null;
        }
        if (!fileExists.test(exePath)) {
            return null;
        }

        return new ParsedCommand(exePath.toString(), args);
    }

    private List<CachedApp> discoverWindowsApps() {
        String script =
                "$paths = @(" +
                "@{ p = 'HKCU:\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*'; src = 'HKCU'; scope = 'User' }," +
                "@{ p = 'HKLM:\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*'; src = 'HKLM'; scope = 'System' }," +
                "@{ p = 'HKLM:\\SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*'; src = 'HKLM-WOW6432'; scope = 'System' }" +
                "); " +
                "$list = @(); " +
                "foreach ($entry in $paths) { " +
                "  Get-ItemProperty -Path $entry.p -ErrorAction SilentlyContinue | ForEach-Object { " +
                "    if (-not [string]::IsNullOrWhiteSpace($_.DisplayName) -and $_.SystemComponent -ne 1 -and [string]::IsNullOrWhiteSpace($_.ParentKeyName)) { " +
                "      $u = [string]$_.UninstallString; " +
                "      if (-not [string]::IsNullOrWhiteSpace($u)) { " +
                "        $sz = 0; if ($_.EstimatedSize) { try { $sz = [int64]$_.EstimatedSize * 1024 } catch { $sz = 0 } }; " +
                "        $list += [PSCustomObject]@{ " +
                "          name = [string]$_.DisplayName; " +
                "          publisher = [string]$_.Publisher; " +
                "          version = [string]$_.DisplayVersion; " +
                "          installDate = [string]$_.InstallDate; " +
                "          sizeBytes = $sz; " +
                "          scope = $entry.scope; " +
                "          source = $entry.src; " +
                "          uninstall = $u; " +
                "          key = [string]$_.PSChildName " +
                "        } " +
                "      } " +
                "    } " +
                "  } " +
                "}; " +
                "@($list) | ConvertTo-Json -Depth 2";

        WindowsCommandExecutor.CommandResult res = commandExecutor.executePowerShell(script, 20);
        if (!res.isSuccess() || res.stdout() == null || res.stdout().isBlank()) {
            return List.of();
        }

        Map<String, CachedApp> dedup = new LinkedHashMap<>();
        try {
            JsonNode root = objectMapper.readTree(res.stdout());
            if (root.isArray()) {
                for (JsonNode node : root) {
                    addWindowsNode(dedup, node);
                }
            } else if (root.isObject()) {
                addWindowsNode(dedup, root);
            }
        } catch (Exception ignored) {
            return List.of();
        }
        return new ArrayList<>(dedup.values());
    }

    private void addWindowsNode(Map<String, CachedApp> dedup, JsonNode node) {
        String name = node.path("name").asString("").trim();
        if (name.isBlank()) {
            return;
        }
        String publisher = firstNonBlank(node.path("publisher").asString(""), "Unknown");
        String version = node.path("version").asString("").trim();
        String installDate = formatInstallDate(node.path("installDate").asString("").trim());
        long sizeBytes = Math.max(0L, node.path("sizeBytes").asLong(0L));
        String scope = node.path("scope").asString("System");
        String source = node.path("source").asString("HKLM");
        String uninstall = node.path("uninstall").asString("").trim();
        String key = node.path("key").asString(name);

        String dedupKey = (name + "|" + version).toLowerCase(Locale.ROOT);
        if (dedup.containsKey(dedupKey)) {
            return;
        }

        String id = stableId(source + ":" + key + ":" + name);
        boolean isSelf = name.toLowerCase(Locale.ROOT).contains("pulseclean");
        ParsedCommand parsed = isSelf ? null : parseWindowsUninstallCommand(uninstall, regularFileChecker);
        boolean requiresElevation = "System".equalsIgnoreCase(scope);

        boolean supported = !isSelf && parsed != null;
        String note;
        if (isSelf) {
            note = "Close PulseClean and uninstall from Windows Settings > Apps.";
        } else if (parsed == null) {
            note = "Uninstall via Windows Settings > Apps (non-standard command).";
        } else if (requiresElevation) {
            note = "Launches native uninstaller (may request UAC).";
        } else {
            note = "Ready to launch native uninstaller.";
        }

        InstalledAppDto dto = new InstalledAppDto(
                id, name, publisher, version, installDate, sizeBytes, scope, source, supported, note
        );
        dedup.put(dedupKey, new CachedApp(dto, uninstall, requiresElevation));
    }

    private List<CachedApp> discoverMacApps() {
        List<CachedApp> apps = new ArrayList<>();
        List<Path> roots = List.of(
                Path.of("/Applications"),
                Path.of(System.getProperty("user.home", "."), "Applications")
        );
        for (Path root : roots) {
            if (!Files.isDirectory(root) || !Files.isReadable(root)) {
                continue;
            }
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(root, "*.app")) {
                for (Path bundle : stream) {
                    String name = bundle.getFileName().toString().replaceFirst("\\.app$", "");
                    String scope = root.toString().startsWith("/Applications") ? "System" : "User";
                    String id = stableId("MAC:" + bundle);
                    InstalledAppDto dto = new InstalledAppDto(
                            id, name, "macOS App", "", "", 0L, scope, "MacApplications", false,
                            "Move to Trash in Finder or run the app's own uninstaller."
                    );
                    apps.add(new CachedApp(dto, "", false));
                }
            } catch (IOException ignored) {
            }
        }
        return apps;
    }

    private List<CachedApp> discoverLinuxApps() {
        List<CachedApp> apps = new ArrayList<>();
        Path dir = Path.of(System.getProperty("user.home", "."), ".local", "share", "applications");
        if (Files.isDirectory(dir) && Files.isReadable(dir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.desktop")) {
                for (Path file : stream) {
                    String name = file.getFileName().toString().replaceFirst("\\.desktop$", "");
                    String id = stableId("LINUX:" + file);
                    InstalledAppDto dto = new InstalledAppDto(
                            id, name, "Linux App", "", "", 0L, "User", "LinuxDesktop", false,
                            "Use your system package manager (apt / dnf / flatpak) to uninstall safely."
                    );
                    apps.add(new CachedApp(dto, "", false));
                }
            } catch (IOException ignored) {
            }
        }
        return apps;
    }

    private List<InstalledAppDto> sortedDtos() {
        return appCache.values().stream()
                .map(CachedApp::dto)
                .sorted(Comparator.comparing(InstalledAppDto::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private String formatInstallDate(String raw) {
        if (raw != null && raw.length() == 8 && raw.chars().allMatch(Character::isDigit)) {
            return raw.substring(0, 4) + "-" + raw.substring(4, 6) + "-" + raw.substring(6, 8);
        }
        return raw == null ? "" : raw;
    }

    private String stableId(String seed) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(seed.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException ex) {
            return Integer.toHexString(seed.hashCode());
        }
    }

    private String psQuote(String value) {
        return "'" + (value == null ? "" : value.replace("'", "''")) + "'";
    }

    private String firstNonBlank(String primary, String fallback) {
        return (primary != null && !primary.isBlank()) ? primary.trim() : fallback;
    }

    record ParsedCommand(String executable, String arguments) {
    }

    private record CachedApp(InstalledAppDto dto, String uninstallCommand, boolean requiresElevation) {
    }
}
