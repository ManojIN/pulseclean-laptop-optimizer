# PulseClean — Laptop Temp Cleanup & Performance Suite

A Spring Boot 4 web application (Java 17) built for safe laptop temporary file cleanup, real-time system health telemetry, and performance enhancement on Windows.

## Key Features
- **Live Telemetry Dashboard (`/api/telemetry`)**: CPU load, RAM/pagefile utilization, disk usage, battery & power plan status, and a 0–100 Health Score with rolling sparklines.
- **Safe Temp & Browser Cache Cleaner (`/api/cleanup/*`)**:
  - Allowlisted targets only (`USER_TEMP`, `WINDOWS_TEMP`, `WINDOWS_WER`, `CHROME_CACHE`, `EDGE_CACHE`, `GRADLE_TEMP`, `NPM_CACHE`, opt-in `RECYCLE_BIN`).
  - Dry-run preview scan with largest-file inspection, minimum age threshold filter (default 24h), symlink rejection, and graceful handling of locked OS files.
- **Performance Enhancer & Process Monitor (`/api/performance/*`)**:
  - Flush Windows DNS resolver cache (`ipconfig /flushdns`)
  - Safe working-set memory trim (`psapi.dll` `EmptyWorkingSet`) for non-critical user apps
  - Windows Power Plan inspector & switcher (`powercfg`)
  - Top CPU/RAM process table with `ProcessGuard` protection against terminating OS/self PIDs
  - One-click **Turbo Boost** combining cleanup, DNS flush, memory trim, and power plan tuning
- **Startup Analyzer & Scheduled Auto-Cleanup (`/api/history`, `/api/automation`)**:
  - Inspects `Win32_StartupCommand` items with boot-impact advice
  - Persisted H2 audit log and configurable background maintenance schedule

## Running Locally
### Windows 10 / 11
For standard user temp, browser caches (Default and `Profile *` folders), process inspection, and RAM trim:
```bat
run-app.bat
```
*(Auto-detects `JAVA_HOME`, `java.exe` on `PATH`, or installed JDKs under `Program Files`.)*

For full Administrator privileges (direct `ipconfig /flushdns` without UAC prompts and `C:\Windows\Temp` cleanup):
```bat
run-as-admin.bat
```

### macOS & Linux
```bash
chmod +x run-app.sh gradlew
./run-app.sh
```
Supports native OS temp/log/crash/browser-cache paths, Trash opt-in cleanup, battery & uptime telemetry (`pmset`/`sysctl` on macOS, `/sys/class/power_supply`/`/proc/uptime` on Linux), startup entries (`~/Library/LaunchAgents`, `~/.config/autostart`), and DNS flush (`dscacheutil` / `resolvectl`).

### Build & Run via Gradle Wrapper
```powershell
.\gradlew.bat clean test bootJar
java -jar build\libs\laptop-optimizer-0.0.1-SNAPSHOT.jar
```

### Package a Standalone Windows Installer (`.exe`)
GitHub Actions ([`.github/workflows/windows-installer.yml`](.github/workflows/windows-installer.yml)) automatically builds `PulseClean-1.0.0.exe` (with bundled Java 17 JRE, Start Menu & Desktop shortcuts, per-user install, and auto-open browser) on `windows-latest` via WiX Toolset + `jpackage` and attaches it to the GitHub Release.

To build locally with WiX Toolset v3 installed:
```powershell
.\scripts\build-windows-app.ps1 -InstallerType exe
```
Or omit `-InstallerType` to build an unpackaged app-image under `build\dist\PulseClean\PulseClean.exe`.

Then open `http://127.0.0.1:8090` in your browser.

## Cloud Download Portal (Render)
On Render (`SPRING_PROFILES_ACTIVE=render`), `OPTIMIZER_PORTAL_MODE=true` serves a **Download Portal** showing the visitor's **browser-reported device specs** (OS, logical CPU cores, approx. RAM on Chromium, battery, display) alongside download links for `PulseClean-1.0.0.exe` (Windows) and source ZIP (macOS/Linux), instead of showing Render's Linux container stats.

This repository includes [Dockerfile](Dockerfile), [render.yaml](render.yaml), and `application-render.properties`:
1. On [Render](https://render.com), choose **New → Web Service** (or **New → Blueprint**) and connect `ManojIN/pulseclean-laptop-optimizer`.
2. Select **Docker** runtime and the **Free** plan, then deploy.
3. Render provides a public HTTPS link (`https://<service-name>.onrender.com`).

`/h2-console` is disabled on Render and JVM heap is capped with `-Xmx320m`.
To protect a public Render URL with login (optional):
- Set `OPTIMIZER_AUTH_ENABLED=true`
- Set `ADMIN_USERNAME` (default `admin`)
- Set a strong `ADMIN_PASSWORD` in Render's Environment Variables
*(Health check `/actuator/health` stays accessible for Render probes.)*
