<#
.SYNOPSIS
    Builds a standalone Windows PulseClean app bundle (with bundled JRE) using JDK jpackage.
.DESCRIPTION
    Produces build\dist\PulseClean\PulseClean.exe so PulseClean can run on other Windows 10/11
    laptops without requiring Java to be installed separately. Pass -InstallerType exe or msi
    if WiX Toolset 3.x+ is installed on your build machine.
#>
param(
    [ValidateSet("app-image", "exe", "msi")]
    [string]$InstallerType = "app-image",
    [string]$AppVersion = "1.1.0"
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot

if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME "bin\jpackage.exe"))) {
    $searchRoots = @(
        "C:\Program Files\Java",
        "C:\Program Files\Eclipse Adoptium",
        "C:\Program Files\Microsoft",
        "C:\Program Files\Amazon Corretto"
    )
    foreach ($root in $searchRoots) {
        if (Test-Path $root) {
            $jdk = Get-ChildItem $root -Directory -Filter "jdk-*" | Sort-Object Name -Descending | Select-Object -First 1
            if ($jdk -and (Test-Path (Join-Path $jdk.FullName "bin\jpackage.exe"))) {
                $env:JAVA_HOME = $jdk.FullName
                break
            }
        }
    }
}

if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME "bin\jpackage.exe"))) {
    throw "JDK 17+ with jpackage.exe not found. Set JAVA_HOME to your JDK directory."
}

$jpackage = Join-Path $env:JAVA_HOME "bin\jpackage.exe"
$inputDir = Join-Path $RepoRoot "build\jpackage-input"
$outputDir = Join-Path $RepoRoot "build\dist"
$jarPath = Join-Path $RepoRoot "build\libs\laptop-optimizer-0.0.1-SNAPSHOT.jar"

Push-Location $RepoRoot
try {
    Write-Host "Building Spring Boot bootJar via Gradle..."
    & .\gradlew.bat bootJar --no-daemon
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle bootJar failed."
    }

    if (Test-Path $inputDir) { Remove-Item $inputDir -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $inputDir | Out-Null
    Copy-Item $jarPath (Join-Path $inputDir "laptop-optimizer.jar") -Force

    if (Test-Path $outputDir) { Remove-Item $outputDir -Recurse -Force }
    New-Item -ItemType Directory -Force -Path $outputDir | Out-Null

    Write-Host "Packaging standalone Windows bundle ($InstallerType) with jpackage..."
    $iconPath = Join-Path $RepoRoot "scripts\pulseclean.ico"
    $jpArgs = @(
        "--type", $InstallerType,
        "--name", "PulseClean",
        "--app-version", $AppVersion,
        "--vendor", "PulseClean",
        "--description", "Laptop Temp Cleanup and Performance Suite",
        "--input", $inputDir,
        "--main-jar", "laptop-optimizer.jar",
        "--dest", $outputDir,
        "--java-options", "-Xmx384m",
        "--java-options", "-Doptimizer.auto-open-browser=true"
    )
    if (Test-Path $iconPath) {
        $jpArgs += @("--icon", $iconPath)
    }
    if ($InstallerType -in @("exe", "msi")) {
        $jpArgs += @(
            "--win-dir-chooser",
            "--win-menu",
            "--win-menu-group", "PulseClean",
            "--win-shortcut",
            "--win-per-user-install",
            "--win-upgrade-uuid", "7e8e3f4a-5c2b-4d6e-9b1f-2a3c4d5e6f70"
        )
    }
    & $jpackage @jpArgs
    if ($LASTEXITCODE -ne 0) {
        throw "jpackage failed with exit code $LASTEXITCODE"
    }

    Write-Host "Done! Standalone bundle created under: $outputDir"
} finally {
    Pop-Location
}
