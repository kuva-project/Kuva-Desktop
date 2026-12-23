# kuva-urnet-core Windows build (cross-compile from Windows, no CGO)
# Usage:  .\build-win.ps1     -> kuva-urnet-win.exe  (windows/amd64)
# Output goes next to this script. Same source as the Android cores
# (libkuvaurnet-*), only GOOS/GOARCH differ.
param()
$ErrorActionPreference = "Stop"

if (-not (Get-Command go -ErrorAction SilentlyContinue)) {
  Write-Host "Go not found. Install it first:" -ForegroundColor Yellow
  Write-Host "  winget install --id GoLang.Go -e" -ForegroundColor Yellow
  Write-Host "then close and reopen this terminal." -ForegroundColor Yellow
  exit 1
}
go version

# caches outside the project (kept between builds) — reuse the Android toolchain dir
$tc = "C:\Users\hp\toolchains"
if (-not (Test-Path $tc)) { $tc = "C:\Users\Ali\toolchains" }
New-Item -ItemType Directory -Force -Path "$tc\gocache","$tc\gomodcache","$tc\gotmp" | Out-Null
$env:GOCACHE     = "$tc\gocache"
$env:GOMODCACHE  = "$tc\gomodcache"
$env:GOTMPDIR    = "$tc\gotmp"

# Iran-friendly module proxy first (same order as the Android build)
$env:GOPROXY     = "https://goproxy.cn,https://proxy.golang.org,direct"
$env:CGO_ENABLED = "0"
$env:GOOS        = "windows"
$env:GOARCH      = "amd64"
$out             = "kuva-urnet-win.exe"

$start = Get-Date
go build -trimpath -ldflags "-s -w -checklinkname=0" -o $out .
if ($LASTEXITCODE -ne 0) { Write-Host "BUILD FAILED" -ForegroundColor Red; exit 1 }

$secs = [int]((Get-Date) - $start).TotalSeconds
$size = "{0:N1}" -f ((Get-Item $out).Length / 1MB)
Write-Host "built $out in ${secs}s, $size MB" -ForegroundColor Green
Write-Host "next: copy it into composeApp\src\jvmMain\resources\engines\urnet\ (053-y self-extractor ships it)"
