package com.laptopoptimizer.service.tools;

import com.laptopoptimizer.config.OptimizerProperties;
import com.laptopoptimizer.dto.AnalysisScope;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Set;

/**
 * Resolves allowlisted folder scopes safely across Windows, macOS, and Linux,
 * honoring explicit test overrides under {@code optimizer.target-path-overrides.SCOPE_*}.
 */
@Component
public class AnalysisScopeResolver {

    private static final Set<String> SKIPPED_DIR_NAMES = Set.of(
            "appdata",
            "application data",
            "local settings",
            "$recycle.bin",
            "system volume information",
            ".ssh",
            ".gnupg",
            ".git",
            ".gradle",
            "node_modules",
            "library"
    );

    private static final Set<String> PROTECTED_FILENAMES = Set.of(
            "desktop.ini",
            "ntuser.dat",
            "ntuser.ini",
            "thumbs.db",
            ".ds_store"
    );

    private static final Set<String> PROTECTED_SYSTEM_EXTENSIONS = Set.of(".sys", ".drv", ".dll");

    private final OptimizerProperties properties;

    public AnalysisScopeResolver(OptimizerProperties properties) {
        this.properties = properties;
    }

    public Path resolveRoot(AnalysisScope scope) {
        if (scope == null) {
            throw new IllegalArgumentException("Analysis scope is required.");
        }

        String overrideKey = "SCOPE_" + scope.name();
        String override = properties.getTargetPathOverrides().get(overrideKey);
        if (override != null && !override.isBlank()) {
            Path overridden = Path.of(override.trim()).toAbsolutePath().normalize();
            validateSafeDirectory(overridden);
            return overridden;
        }

        String userHome = System.getProperty("user.home", ".");
        Path resolved = switch (scope) {
            case DOWNLOADS -> Paths.get(userHome, "Downloads");
            case DOCUMENTS -> Paths.get(userHome, "Documents");
            case DESKTOP -> Paths.get(userHome, "Desktop");
            case PICTURES -> Paths.get(userHome, "Pictures");
            case VIDEOS -> Paths.get(userHome, "Videos");
            case TEMP -> {
                String envTemp = System.getenv("TEMP");
                String raw = (envTemp != null && !envTemp.isBlank()) ? envTemp : System.getProperty("java.io.tmpdir", "/tmp");
                yield Paths.get(raw);
            }
            case USER_PROFILE -> Paths.get(userHome);
        };

        Path normalized = resolved.toAbsolutePath().normalize();
        validateSafeDirectory(normalized);
        return normalized;
    }

    public boolean shouldSkipDirectory(Path root, Path dir, AnalysisScope scope) {
        if (dir.equals(root)) {
            return false;
        }
        if (Files.isSymbolicLink(dir)) {
            return true;
        }
        String name = dir.getFileName() != null ? dir.getFileName().toString().toLowerCase(Locale.ROOT) : "";
        if (SKIPPED_DIR_NAMES.contains(name)) {
            return true;
        }
        if (scope == AnalysisScope.USER_PROFILE && name.startsWith(".") && dir.getParent() != null && dir.getParent().equals(root)) {
            return true;
        }
        return false;
    }

    public boolean isProtectedFile(Path root, Path file) {
        if (file == null || root == null || Files.isSymbolicLink(file)) {
            return true;
        }
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedFile = file.toAbsolutePath().normalize();
        if (!normalizedFile.startsWith(normalizedRoot) || normalizedFile.equals(normalizedRoot)) {
            return true;
        }
        String fileName = normalizedFile.getFileName() != null
                ? normalizedFile.getFileName().toString().toLowerCase(Locale.ROOT)
                : "";
        if (PROTECTED_FILENAMES.contains(fileName)) {
            return true;
        }
        for (String ext : PROTECTED_SYSTEM_EXTENSIONS) {
            if (fileName.endsWith(ext)) {
                return true;
            }
        }
        // Reject files residing inside skipped sensitive directory segments relative to root
        Path relative = normalizedRoot.relativize(normalizedFile);
        for (int i = 0; i < relative.getNameCount() - 1; i++) {
            String segment = relative.getName(i).toString().toLowerCase(Locale.ROOT);
            if (SKIPPED_DIR_NAMES.contains(segment)) {
                return true;
            }
        }
        return false;
    }

    private void validateSafeDirectory(Path normalized) {
        if (normalized.getParent() == null) {
            throw new IllegalArgumentException("Scanning a drive root is not allowed.");
        }
        if (Files.isSymbolicLink(normalized)) {
            throw new IllegalArgumentException("Scanning symbolic link roots is not allowed.");
        }
    }
}
