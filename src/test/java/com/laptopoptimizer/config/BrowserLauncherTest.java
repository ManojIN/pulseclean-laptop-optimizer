package com.laptopoptimizer.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class BrowserLauncherTest {

    @Test
    void buildsStandaloneAppWindowArgumentsWithoutBrowserChrome() {
        Path profileDir = Path.of("C:\\Users\\Test\\AppData\\Local\\PulseClean\\AppWindow");
        List<String> cmd = BrowserLauncher.buildAppWindowCommand(
                "C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe",
                "http://127.0.0.1:8090",
                profileDir
        );

        assertTrue(cmd.contains("--app=http://127.0.0.1:8090"));
        assertTrue(cmd.contains("--window-size=1220,780"));
        assertTrue(cmd.contains("--no-first-run"));
        assertTrue(cmd.contains("--no-default-browser-check"));
        assertTrue(cmd.stream().anyMatch(a -> a.startsWith("--user-data-dir=")));
    }
}
