package com.laptopoptimizer.service.cleanup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CleanupSafetyValidatorTest {

    private final CleanupSafetyValidator validator = new CleanupSafetyValidator();

    @Test
    void rejectsDriveRootsAndCriticalOsDirectories() {
        assertFalse(validator.isSafeTargetRoot(Path.of("C:\\"), false));
        assertFalse(validator.isSafeTargetRoot(Path.of("C:\\Windows"), false));
        assertFalse(validator.isSafeTargetRoot(Path.of("C:\\Windows\\System32"), false));
        assertFalse(validator.isSafeTargetRoot(Path.of("C:\\Users"), false));
        assertFalse(validator.isSafeTargetRoot(Path.of(System.getProperty("user.home")), false));
        assertFalse(validator.isSafeTargetRoot(Path.of("/"), false));
    }

    @Test
    void rejectsMacOsAndLinuxProtectedFiles(@TempDir Path tempDir) throws Exception {
        Path root = Files.createDirectory(tempDir.resolve("safe-cache"));
        Path dsStore = Files.writeString(root.resolve(".DS_Store"), "finder");
        assertFalse(validator.isSafeDeletableFile(root, dsStore));
    }

    @Test
    void allowsScopedTempFolderAndBlocksTraversalOrProtectedFiles(@TempDir Path tempDir) throws Exception {
        Path root = Files.createDirectory(tempDir.resolve("safe-temp"));
        Path normalFile = Files.writeString(root.resolve("old-log.tmp"), "junk");
        Path outsideFile = Files.writeString(tempDir.resolve("outside.txt"), "keep");
        Path desktopIni = Files.writeString(root.resolve("desktop.ini"), "settings");

        assertTrue(validator.isSafeTargetRoot(root, true));
        assertTrue(validator.isSafeDeletableFile(root, normalFile));
        assertFalse(validator.isSafeDeletableFile(root, root));
        assertFalse(validator.isSafeDeletableFile(root, outsideFile));
        assertFalse(validator.isSafeDeletableFile(root, desktopIni));
    }
}
