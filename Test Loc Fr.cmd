@echo off
rem Clean location-pin test - cmd passes quotes verbatim (PS 5.1 mangles them)
rem Kill any leftover manual instance first
taskkill /f /im kuva-urnet-win.exe >nul 2>&1

"%USERPROFILE%\.kuva-vpn\engines\urnet\kuva-urnet-win.exe" ^
  -run ^
  -state "%USERPROFILE%\.kuva-vpn\urnet\state" ^
  -account "%USERPROFILE%\.kuva-vpn\urnet\account.jwt" ^
  -socks 127.0.0.1:10850 ^
  -desc kuva-test ^
  -egress 11 ^
  -location "{\"connect_location_id\":{\"location_id\":\"018bab1d-6bf9-39cb-6503-0c129a3a29ba\"}}" 2>&1 | findstr /b "[ur]"

pause
