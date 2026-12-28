package com.laptopoptimizer.service.tools;

import com.laptopoptimizer.dto.InstalledAppDto;
import com.laptopoptimizer.dto.UninstallResultDto;
import com.laptopoptimizer.service.history.OptimizationHistoryService;
import com.laptopoptimizer.service.system.WindowsCommandExecutor;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InstalledAppsServiceTest {

    @Test
    void parsesMsiAndQuotedExeAndRejectsInjectionOrShells() {
        InstalledAppsService.ParsedCommand msi = InstalledAppsService.parseWindowsUninstallCommand(
                "MsiExec.exe /I{12345678-1234-1234-1234-1234567890AB}",
                path -> false
        );
        assertNotNull(msi);
        assertEquals("msiexec.exe", msi.executable());
        assertEquals("/x {12345678-1234-1234-1234-1234567890AB}", msi.arguments());

        InstalledAppsService.ParsedCommand quoted = InstalledAppsService.parseWindowsUninstallCommand(
                "\"C:\\Program Files\\DemoApp\\unins000.exe\" /VERYSILENT",
                path -> true
        );
        assertNotNull(quoted);
        assertTrue(quoted.executable().endsWith("unins000.exe"));
        assertEquals("/VERYSILENT", quoted.arguments());

        InstalledAppsService.ParsedCommand unquotedWithSpaces = InstalledAppsService.parseWindowsUninstallCommand(
                "C:\\Program Files\\Demo App\\uninstall.exe /S",
                path -> true
        );
        assertNotNull(unquotedWithSpaces);
        assertTrue(unquotedWithSpaces.executable().endsWith("uninstall.exe"));
        assertEquals("/S", unquotedWithSpaces.arguments());

        // Reject shell commands & command injection metacharacters
        assertNull(InstalledAppsService.parseWindowsUninstallCommand("cmd.exe /c del C:\\foo", path -> true));
        assertNull(InstalledAppsService.parseWindowsUninstallCommand("powershell.exe -Command whoami", path -> true));
        assertNull(InstalledAppsService.parseWindowsUninstallCommand("\"C:\\App\\unins.exe\" /S & calc.exe", path -> true));
        assertNull(InstalledAppsService.parseWindowsUninstallCommand("\"C:\\App\\unins.exe\" $(whoami)", path -> true));
        assertNull(InstalledAppsService.parseWindowsUninstallCommand("\"C:\\App\\missing.exe\"", path -> false));
    }

    @Test
    void listsAppsProtectsSelfAndLaunchesValidatedUninstaller() {
        WindowsCommandExecutor executor = mock(WindowsCommandExecutor.class);
        OptimizationHistoryService history = mock(OptimizationHistoryService.class);
        when(executor.isWindows()).thenReturn(true);

        String fakeJson = """
                [
                  {
                    "name": "PulseClean",
                    "publisher": "PulseClean",
                    "version": "1.0.0",
                    "installDate": "20261228",
                    "sizeBytes": 107044352,
                    "scope": "User",
                    "source": "HKCU",
                    "uninstall": "MsiExec.exe /I{AAAAAAAA-BBBB-CCCC-DDDD-EEEEEEEEEEEE}",
                    "key": "PulseClean"
                  },
                  {
                    "name": "Sample Note App",
                    "publisher": "Example Corp",
                    "version": "2.4.1",
                    "installDate": "20261015",
                    "sizeBytes": 52428800,
                    "scope": "User",
                    "source": "HKCU",
                    "uninstall": "MsiExec.exe /I{11111111-2222-3333-4444-555555555555}",
                    "key": "SampleNote"
                  }
                ]
                """;
        when(executor.executePowerShell(anyString(), anyInt()))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, fakeJson, "", false))
                .thenReturn(new WindowsCommandExecutor.CommandResult(0, "LAUNCHED", "", false));

        InstalledAppsService service = new InstalledAppsService(executor, history, new ObjectMapper(), (Path p) -> true);
        List<InstalledAppDto> apps = service.listInstalledApps(true);

        assertEquals(2, apps.size());
        InstalledAppDto selfApp = apps.stream().filter(a -> a.name().equals("PulseClean")).findFirst().orElseThrow();
        InstalledAppDto sampleApp = apps.stream().filter(a -> a.name().equals("Sample Note App")).findFirst().orElseThrow();

        assertFalse(selfApp.uninstallSupported());
        assertEquals("2026-12-28", selfApp.installDate());
        assertThrows(IllegalStateException.class, () -> service.uninstallApp(selfApp.id()));

        assertTrue(sampleApp.uninstallSupported());
        UninstallResultDto result = service.uninstallApp(sampleApp.id());
        assertTrue(result.success());
        assertTrue(result.launchedInteractive());
        assertEquals("Sample Note App", result.appName());

        assertThrows(IllegalArgumentException.class, () -> service.uninstallApp("unknown-id-from-client"));
    }
}
