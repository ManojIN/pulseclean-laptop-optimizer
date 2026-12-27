package com.laptopoptimizer.service.cleanup;

import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Enforces strict filesystem safety boundaries before scanning or deleting temp/cache files
 * across Windows, macOS, and Linux.
 */
@Component
public class CleanupSafetyValidator {

    private static final Set<String> PROTECTED_EXTENSIONS = Set.of(".sys", ".drv", ".dll", ".exe");
    private static final Set<String> PROTECTED_FILENAMES = Set.of("desktop.ini", "ntuser.dat", "thumbs.db", ".ds_store");
    private static final Set<String> PROTECTED_UNIX_ROOTS = Set.of(
            "/system", "/usr", "/bin", "/sbin", "/etc", "/lib", "/lib64",
            "/var", "/applications", "/users", "/home", "/library"
    );

    public boolean isSafeTargetRoot(Path rootPath, boolean allowTestOverride) {
        if (rootPath == null) {
            return false;
        }
        Path normalized = rootPath.toAbsolutePath().normalize();
        if (normalized.getParent() == null) {
            return false; // Never operate on drive root (C:\ or /)
        }
        if (Files.isSymbolicLink(normalized)) {
            return false;
        }

        String lower = normalized.toString().toLowerCase(Locale.ROOT);
        if (!allowTestOverride) {
            String userHome = Path.of(System.getProperty("user.home", "")).toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
            String winDir = Path.of(System.getenv("WINDIR") != null ? System.getenv("WINDIR") : "C:\\Windows")
                    .toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);

            if (lower.equals(userHome)
                    || lower.equals(winDir)
                    || lower.equals("c:\\users")
                    || lower.equals("c:\\program files")
                    || lower.equals("c:\\program files (x86)")
                    || lower.startsWith(winDir + "\\system32")
                    || PROTECTED_UNIX_ROOTS.contains(lower)
                    || lower.startsWith("/system/")
                    || lower.startsWith("/usr/")) {
                return false;
            }
        }
        return true;
    }

    public boolean isSafeDeletableFile(Path normalizedRoot, Path candidateFile) {
        if (candidateFile == null || normalizedRoot == null) {
            return false;
        }
        if (Files.isSymbolicLink(candidateFile)) {
            return false;
        }
        Path normalizedFile = candidateFile.toAbsolutePath().normalize();
        if (!normalizedFile.startsWith(normalizedRoot) || normalizedFile.equals(normalizedRoot)) {
            return false;
        }
        String fileName = normalizedFile.getFileName().toString().toLowerCase(Locale.ROOT);
        if (PROTECTED_FILENAMES.contains(fileName)) {
            return false;
        }
        String rootLower = normalizedRoot.toString().toLowerCase(Locale.ROOT);
        for (String ext : PROTECTED_EXTENSIONS) {
            if (fileName.endsWith(ext) && rootLower.contains("\\windows\\")) {
                return false;
            }
        }
        return true;
    }
}
