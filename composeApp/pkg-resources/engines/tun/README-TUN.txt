KUVA Desktop - TUN mode (full-system VPN)
=========================================

Files needed in engines/tun/:
  tun2socks.exe  (xjasonlyu/tun2socks v2.7.0, windows-amd64)
  wintun.dll     (wintun 0.14.1, bin/amd64)

Admin manifest (Kuva.exe.manifest): copy NEXT TO the app exe and rename
it to <ExeName>.manifest (e.g. Kuva.exe -> Kuva.exe.manifest). Any
double-click on the exe or its shortcuts then launches the app elevated
(one UAC prompt per launch) so route/netsh always succeed.

The app automates everything (PATCH 053):
  1. spawns tun2socks --device KuvaTun --proxy socks5://127.0.0.1:<socksPort>
  2. netsh sets adapter IP 198.18.0.1/24 (tun2socks does NOT set an IP)
  3. HOST ROUTES for the active config's server IPs via the real gateway
     (loop prevention: without them xray traffic enters the TUN again)
  4. route add 0.0.0.0 mask 128.0.0.0 198.18.0.1
     route add 128.0.0.0 mask 128.0.0.0 198.18.0.1
  5. on disconnect every route is deleted (full-mask form) and tun2socks
     is killed; a dirty leftover from a crash is cleaned at next startup.

Toggle: Settings -> desktopTun (default ON).
Manual test: curl.exe ifconfig.me -> must show the exit server IP.
