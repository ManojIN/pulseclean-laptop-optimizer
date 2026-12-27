@echo off
setlocal
if not defined JAVA_HOME (
    if exist "C:\Program Files\Java\jdk-17\bin\java.exe" (
        set "JAVA_HOME=C:\Program Files\Java\jdk-17"
    )
)
echo Starting PulseClean Laptop Optimizer on http://127.0.0.1:8090 ...
call "%~dp0mvnw.cmd" spring-boot:run
