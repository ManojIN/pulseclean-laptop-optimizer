package com.laptopoptimizer.service.cleanup;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.CleanupCategory;
import com.laptopoptimizer.dto.CleanupTargetInfo;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Defines curated, allowlisted cleanup targets across Windows, macOS, and Linux hosts
 * and supports configuration overrides for isolated testing.
 */
@Component
public class CleanupTargetRegistry {

    public static final String USER_TEMP = "USER_TEMP";
    public static final String WINDOWS_TEMP = "WINDOWS_TEMP";
    public static final String WINDOWS_WER = "WINDOWS_WER";
    public static final String CHROME_CACHE = "CHROME_CACHE";
    public static final String EDGE_CACHE = "EDGE_CACHE";
    public static final String GRADLE_TEMP = "GRADLE_TEMP";
    public static final String NPM_CACHE = "NPM_CACHE";
    public static final String RECYCLE_BIN = "RECYCLE_BIN";

    private final OptimizerProperties properties;

    public CleanupTargetRegistry(OptimizerProperties properties) {
        this.properties = properties;
    }

    public List<CleanupTargetInfo> listAllTargets() {
        Map<String, CleanupTargetInfo> definitions = buildDefinitions();
        return List.copyOf(definitions.values());
    }

    public Optional<CleanupTargetInfo> findById(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(buildDefinitions().get(id));
    }

    public List<String> getDefaultSelectedIds() {
        return listAllTargets().stream()
                .filter(CleanupTargetInfo::selectedByDefault)
                .map(CleanupTargetInfo::id)
                .toList();
    }

    public boolean isOverriddenTarget(String targetId) {
        return properties.getTargetPathOverrides().containsKey(targetId);
    }

    private Map<String, CleanupTargetInfo> buildDefinitions() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return buildWindowsDefinitions();
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return buildMacDefinitions();
        }
        return buildLinuxDefinitions();
    }

    private Map<String, CleanupTargetInfo> buildWindowsDefinitions() {
        Map<String, CleanupTargetInfo> map = new LinkedHashMap<>();

        String userTemp = firstNonBlank(System.getenv("TEMP"), System.getProperty("java.io.tmpdir"));
        String localAppData = firstNonBlank(System.getenv("LOCALAPPDATA"),
                Paths.get(System.getProperty("user.home", "."), "AppData", "Local").toString());
        String userHome = System.getProperty("user.home", ".");
        String winDir = firstNonBlank(System.getenv("WINDIR"), "C:\\Windows");

        register(map, new CleanupTargetInfo(
                USER_TEMP,
                "User Temp Files",
                CleanupCategory.SYSTEM_TEMP,
                "Application temporary installers, scratch buffers, and leftover session files in %TEMP%.",
                resolvePaths(USER_TEMP, List.of(userTemp)),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                WINDOWS_TEMP,
                "Windows System Temp",
                CleanupCategory.SYSTEM_TEMP,
                "OS-wide temporary staging files in C:\\Windows\\Temp (in-use or admin-locked items are skipped safely).",
                resolvePaths(WINDOWS_TEMP, List.of(Paths.get(winDir, "Temp").toString())),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                WINDOWS_WER,
                "Crash Dumps & Error Reports",
                CleanupCategory.DIAGNOSTICS,
                "Windows Error Reporting archives and local crash dump logs.",
                resolvePaths(WINDOWS_WER, List.of(
                        Paths.get(localAppData, "Microsoft", "Windows", "WER", "ReportArchive").toString(),
                        Paths.get(localAppData, "Microsoft", "Windows", "WER", "ReportQueue").toString(),
                        Paths.get(localAppData, "CrashDumps").toString()
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                CHROME_CACHE,
                "Google Chrome Cache",
                CleanupCategory.BROWSER_CACHE,
                "Cached web assets, shader cache, and code cache across Default and Profile folders (passwords/cookies untouched).",
                resolvePaths(CHROME_CACHE, collectChromiumCachePaths(
                        Paths.get(localAppData, "Google", "Chrome", "User Data")
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                EDGE_CACHE,
                "Microsoft Edge Cache",
                CleanupCategory.BROWSER_CACHE,
                "Cached web assets, shader cache, and code cache across Default and Profile folders (passwords/cookies untouched).",
                resolvePaths(EDGE_CACHE, collectChromiumCachePaths(
                        Paths.get(localAppData, "Microsoft", "Edge", "User Data")
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                GRADLE_TEMP,
                "Gradle Temp Worker Cache",
                CleanupCategory.DEV_CACHE,
                "Stale Gradle daemon/worker temp files inside .gradle\\.tmp (leaves downloaded dependencies intact).",
                resolvePaths(GRADLE_TEMP, List.of(Paths.get(userHome, ".gradle", ".tmp").toString())),
                false, false, false
        ));

        register(map, new CleanupTargetInfo(
                NPM_CACHE,
                "npm Package Cache",
                CleanupCategory.DEV_CACHE,
                "Node.js npm local HTTP/content cache (_cacache).",
                resolvePaths(NPM_CACHE, List.of(Paths.get(localAppData, "npm-cache", "_cacache").toString())),
                false, false, false
        ));

        register(map, new CleanupTargetInfo(
                RECYCLE_BIN,
                "Windows Recycle Bin",
                CleanupCategory.RECYCLE_BIN,
                "Permanently empties items currently inside the Windows Recycle Bin when explicitly selected.",
                List.of("Shell::RecycleBin"),
                false, true, true
        ));

        return map;
    }

    private Map<String, CleanupTargetInfo> buildMacDefinitions() {
        Map<String, CleanupTargetInfo> map = new LinkedHashMap<>();
        String userHome = System.getProperty("user.home", ".");
        String tmpDir = System.getProperty("java.io.tmpdir", "/tmp");

        register(map, new CleanupTargetInfo(
                USER_TEMP,
                "User Temp Files",
                CleanupCategory.SYSTEM_TEMP,
                "Per-user temporary scratch files inside macOS temp directory.",
                resolvePaths(USER_TEMP, List.of(tmpDir)),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                WINDOWS_TEMP,
                "macOS User Application Logs",
                CleanupCategory.SYSTEM_TEMP,
                "Accumulated app log files in ~/Library/Logs (active locked logs are skipped safely).",
                resolvePaths(WINDOWS_TEMP, List.of(Paths.get(userHome, "Library", "Logs").toString())),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                WINDOWS_WER,
                "macOS Diagnostic Crash Reports",
                CleanupCategory.DIAGNOSTICS,
                "Diagnostic reports and crash logs stored under ~/Library/Logs/DiagnosticReports.",
                resolvePaths(WINDOWS_WER, List.of(Paths.get(userHome, "Library", "Logs", "DiagnosticReports").toString())),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                CHROME_CACHE,
                "Google Chrome Cache",
                CleanupCategory.BROWSER_CACHE,
                "Cached web assets and code cache only (bookmarks, cookies, and passwords stay untouched).",
                resolvePaths(CHROME_CACHE, collectMacLinuxBrowserCachePaths(
                        Paths.get(userHome, "Library", "Caches", "Google", "Chrome")
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                EDGE_CACHE,
                "Microsoft Edge Cache",
                CleanupCategory.BROWSER_CACHE,
                "Cached web assets and code cache only (bookmarks, cookies, and passwords stay untouched).",
                resolvePaths(EDGE_CACHE, collectMacLinuxBrowserCachePaths(
                        Paths.get(userHome, "Library", "Caches", "Microsoft Edge")
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                GRADLE_TEMP,
                "Gradle Temp Worker Cache",
                CleanupCategory.DEV_CACHE,
                "Stale Gradle daemon/worker temp files inside ~/.gradle/.tmp.",
                resolvePaths(GRADLE_TEMP, List.of(Paths.get(userHome, ".gradle", ".tmp").toString())),
                false, false, false
        ));

        register(map, new CleanupTargetInfo(
                NPM_CACHE,
                "npm Package Cache",
                CleanupCategory.DEV_CACHE,
                "Node.js npm local HTTP/content cache (~/.npm/_cacache).",
                resolvePaths(NPM_CACHE, List.of(Paths.get(userHome, ".npm", "_cacache").toString())),
                false, false, false
        ));

        register(map, new CleanupTargetInfo(
                RECYCLE_BIN,
                "macOS Trash",
                CleanupCategory.RECYCLE_BIN,
                "Permanently removes items inside ~/.Trash when explicitly selected.",
                resolvePaths(RECYCLE_BIN, List.of(Paths.get(userHome, ".Trash").toString())),
                false, true, false
        ));

        return map;
    }

    private Map<String, CleanupTargetInfo> buildLinuxDefinitions() {
        Map<String, CleanupTargetInfo> map = new LinkedHashMap<>();
        String userHome = System.getProperty("user.home", ".");
        String xdgCache = firstNonBlank(System.getenv("XDG_CACHE_HOME"), Paths.get(userHome, ".cache").toString());
        String tmpDir = System.getProperty("java.io.tmpdir", "/tmp");

        register(map, new CleanupTargetInfo(
                USER_TEMP,
                "User Temp Files",
                CleanupCategory.SYSTEM_TEMP,
                "Temporary scratch files inside the host temp directory (age filter protects active sessions).",
                resolvePaths(USER_TEMP, List.of(tmpDir)),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                WINDOWS_TEMP,
                "Thumbnail Cache",
                CleanupCategory.SYSTEM_TEMP,
                "Cached image and video thumbnails under ~/.cache/thumbnails.",
                resolvePaths(WINDOWS_TEMP, List.of(Paths.get(xdgCache, "thumbnails").toString())),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                WINDOWS_WER,
                "Crash Dumps & Core Reports",
                CleanupCategory.DIAGNOSTICS,
                "Local crash reports in ~/.local/share/coredump and /var/crash (skipped if restricted).",
                resolvePaths(WINDOWS_WER, List.of(
                        Paths.get(userHome, ".local", "share", "coredump").toString(),
                        "/var/crash"
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                CHROME_CACHE,
                "Google Chrome Cache",
                CleanupCategory.BROWSER_CACHE,
                "Cached web assets and code cache only (bookmarks, cookies, and passwords stay untouched).",
                resolvePaths(CHROME_CACHE, collectMacLinuxBrowserCachePaths(
                        Paths.get(xdgCache, "google-chrome")
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                EDGE_CACHE,
                "Microsoft Edge Cache",
                CleanupCategory.BROWSER_CACHE,
                "Cached web assets and code cache only (bookmarks, cookies, and passwords stay untouched).",
                resolvePaths(EDGE_CACHE, collectMacLinuxBrowserCachePaths(
                        Paths.get(xdgCache, "microsoft-edge")
                )),
                true, false, false
        ));

        register(map, new CleanupTargetInfo(
                GRADLE_TEMP,
                "Gradle Temp Worker Cache",
                CleanupCategory.DEV_CACHE,
                "Stale Gradle daemon/worker temp files inside ~/.gradle/.tmp.",
                resolvePaths(GRADLE_TEMP, List.of(Paths.get(userHome, ".gradle", ".tmp").toString())),
                false, false, false
        ));

        register(map, new CleanupTargetInfo(
                NPM_CACHE,
                "npm Package Cache",
                CleanupCategory.DEV_CACHE,
                "Node.js npm local HTTP/content cache (~/.npm/_cacache).",
                resolvePaths(NPM_CACHE, List.of(Paths.get(userHome, ".npm", "_cacache").toString())),
                false, false, false
        ));

        register(map, new CleanupTargetInfo(
                RECYCLE_BIN,
                "Desktop Trash",
                CleanupCategory.RECYCLE_BIN,
                "Permanently removes items inside ~/.local/share/Trash/files when explicitly selected.",
                resolvePaths(RECYCLE_BIN, List.of(Paths.get(userHome, ".local", "share", "Trash", "files").toString())),
                false, true, false
        ));

        return map;
    }

    private List<String> collectChromiumCachePaths(Path userDataDir) {
        List<String> paths = new ArrayList<>();
        for (Path profileDir : discoverProfileDirs(userDataDir)) {
            paths.add(profileDir.resolve("Cache").resolve("Cache_Data").toString());
            paths.add(profileDir.resolve("Code Cache").toString());
            paths.add(profileDir.resolve("GPUCache").toString());
        }
        return paths;
    }

    private List<String> collectMacLinuxBrowserCachePaths(Path cacheRoot) {
        List<String> paths = new ArrayList<>();
        for (Path profileDir : discoverProfileDirs(cacheRoot)) {
            paths.add(profileDir.resolve("Cache").resolve("Cache_Data").toString());
            paths.add(profileDir.resolve("Code Cache").toString());
        }
        return paths;
    }

    private List<Path> discoverProfileDirs(Path baseDir) {
        List<Path> profiles = new ArrayList<>();
        profiles.add(baseDir.resolve("Default"));
        if (Files.isDirectory(baseDir) && Files.isReadable(baseDir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(baseDir, "Profile *")) {
                for (Path entry : stream) {
                    if (Files.isDirectory(entry)) {
                        profiles.add(entry);
                    }
                }
            } catch (IOException ignored) {
            }
        }
        return profiles;
    }

    private void register(Map<String, CleanupTargetInfo> map, CleanupTargetInfo info) {
        map.put(info.id(), info);
    }

    private List<String> resolvePaths(String targetId, List<String> defaults) {
        String override = properties.getTargetPathOverrides().get(targetId);
        if (override != null && !override.isBlank()) {
            List<String> parsed = new ArrayList<>();
            for (String segment : override.split(";")) {
                if (!segment.isBlank()) {
                    parsed.add(Path.of(segment.trim()).toAbsolutePath().normalize().toString());
                }
            }
            if (!parsed.isEmpty()) {
                return parsed;
            }
        }
        return defaults.stream()
                .filter(p -> p != null && !p.isBlank())
                .map(p -> Path.of(p).toAbsolutePath().normalize().toString())
                .distinct()
                .toList();
    }

    private String firstNonBlank(String primary, String fallback) {
        return (primary != null && !primary.isBlank()) ? primary : fallback;
    }
}
