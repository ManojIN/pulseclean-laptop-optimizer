@echo off
setlocal EnableDelayedExpansion

set "VALID_JAVA=0"
if defined JAVA_HOME (
    if exist "%JAVA_HOME%\bin\java.exe" (
        "%JAVA_HOME%\bin\java.exe" -version 2>&1 | findstr /R /C:"version \"1[7-9]\." /C:"version \"[2-9][0-9]\." >nul && set "VALID_JAVA=1"
    )
)

if "%VALID_JAVA%"=="0" (
    set "JAVA_HOME="
    for %%D in (
        "C:\Program Files\Java"
        "C:\Program Files\Eclipse Adoptium"
        "C:\Program Files\Microsoft"
        "C:\Program Files\Amazon Corretto"
    ) do (
        if exist "%%~D" (
            for /d %%J in ("%%~D\jdk-2*" "%%~D\jdk-19*" "%%~D\jdk-18*" "%%~D\jdk-17*") do (
                if not defined JAVA_HOME if exist "%%~J\bin\java.exe" (
                    set "JAVA_HOME=%%~J"
                )
            )
        )
    )
)

if not defined JAVA_HOME (
    for /f "delims=" %%P in ('where java.exe 2^>nul') do (
        if not defined JAVA_HOME (
            for %%I in ("%%~dpP..") do set "JAVA_HOME=%%~fI"
        )
    )
)

if not defined JAVA_HOME (
    echo ERROR: Could not locate JDK 17+. Install Java 17 or set JAVA_HOME and try again.
    pause
    exit /b 1
)

echo Using JAVA_HOME=%JAVA_HOME%
echo Starting PulseClean Laptop Optimizer on http://127.0.0.1:8090 ...
call "%~dp0gradlew.bat" bootRun
