# PATCH 072c - make tunfd.go Linux/Android-only + Windows SOCKS-only stub
# tunfd.go implements the Android fd hand-off (unix socket + SCM_RIGHTS +
# sdk.IoLoop) which does not exist on Windows: syscall.CmsgSpace and the
# IoLoop symbols are undefined for GOOS=windows. The desktop engine does
# NOT need it - xray owns the desktop TUN and the URnet core only serves
# its local SOCKS (run.go's -socks job). Fix: tag tunfd.go linux/android,
# add tunfd_windows.go with a serveTun stub that refuses cleanly.
$ErrorActionPreference = "Stop"
$root = "D:\My Project\Kuva-Desktop"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

function Read-Norm([string]$full) {
  $t = [System.IO.File]::ReadAllText($full, [System.Text.Encoding]::UTF8)
  return $t -replace "`r`n", "`n"
}
function Write-Norm([string]$full, [string]$text) {
  [System.IO.File]::WriteAllText($full, $text, $utf8NoBom)
}

# ---------- edit 1: linux/android-only build tag on tunfd.go ----------
$tun = Join-Path $root "urnet\tunfd.go"
if (-not (Test-Path $tun)) { throw "missing: $tun" }
$t = Read-Norm $tun
if ($t.IndexOf("//go:build", [System.StringComparison]::Ordinal) -ge 0) {
  Write-Host "SKIP edit 1: tunfd.go already tagged"
} else {
  $anchorA = @'
package main

// patch 391: the VPN's TUN rides the SDK's OWN packet path
'@
  $anchorR = @'
//go:build linux

// PATCH 072c: Android/Go-desktop(Linux) only. The fd hand-off below uses
// unix-socket SCM_RIGHTS and sdk.IoLoop, neither of which exists on
// Windows; GOOS=android satisfies the linux constraint so the Android
// cores keep building unchanged. Windows gets tunfd_windows.go instead.
package main

// patch 391: the VPN's TUN rides the SDK's OWN packet path
'@
  if ($t.IndexOf($anchorA, [System.StringComparison]::Ordinal) -lt 0) {
    throw "ANCHOR NOT FOUND (tunfd.go package head - paste the first lines of urnet\tunfd.go)"
  }
  $t = $t.Replace($anchorA, $anchorR)
  Write-Norm $tun $t
  Write-Host "OK edit 1: tunfd.go tagged //go:build linux"
}

# ---------- edit 2: windows stub ----------
$stub = Join-Path $root "urnet\tunfd_windows.go"
$stubText = @'
//go:build windows

// PATCH 072c: the Android TUN hand-off (fd over a unix socket, sdk.IoLoop
// packet loop) does not exist on Windows. The desktop engine keeps xray as
// the TUN owner and rides the URnet core's local SOCKS server only (the
// -socks job in run.go), so the tun-socket job is refused cleanly here.
package main

import (
	"errors"

	"github.com/urnetwork/sdk/v2026"
)

func serveTun(device *sdk.DeviceLocal, sockPath string) error {
	return errors.New("tun socket hand-off is Windows-unavailable; the desktop engine serves SOCKS only")
}
'@
Write-Norm $stub $stubText
Write-Host "OK edit 2: tunfd_windows.go stub written"

Write-Host ""
Write-Host "PATCH 072c applied."
Write-Host "--- test ---"
Write-Host "  cd urnet; .\build-win.ps1   -> expect: built kuva-urnet-win.exe"
