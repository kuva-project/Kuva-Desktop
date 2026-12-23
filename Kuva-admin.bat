@echo off
rem Kuva VPN desktop launcher (patch 053-l) - self-elevating
net session >nul 2>&1
if %errorlevel% neq 0 (
  echo Requesting administrator rights...
  powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
  exit /b
)
cd /d "D:\My Project\Kuva-Desktop\composeApp\build\compose\binaries\main\app\KUVAVpn"
start "" "D:\My Project\Kuva-Desktop\composeApp\build\compose\binaries\main\app\KUVAVpn\KUVAVpn.exe"
exit
