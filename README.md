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
For standard user temp, browser caches, process inspection, and RAM trim:
```bat
run-app.bat
```
For full Administrator privileges (direct `ipconfig /flushdns` without UAC prompts and `C:\Windows\Temp` cleanup):
```bat
run-as-admin.bat
```
Or via Gradle Wrapper:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat bootRun
```
Build executable JAR and run tests:
```powershell
.\gradlew.bat clean test bootJar
java -jar build\libs\laptop-optimizer-0.0.1-SNAPSHOT.jar
```
Then open `http://127.0.0.1:8090` in your browser.
