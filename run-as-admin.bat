@echo off
setlocal
echo Requesting Windows Administrator elevation for PulseClean...
powershell.exe -NoProfile -ExecutionPolicy Bypass -Command "Start-Process -FilePath 'cmd.exe' -ArgumentList '/c','\"%~dp0run-app.bat\"' -WorkingDirectory '%~dp0' -Verb RunAs"
