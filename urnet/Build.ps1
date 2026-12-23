# kuva-urnet-core Windows build (PowerShell)
# Usage:  .\build.ps1 arm64   -> libkuvaurnet-arm64-v8a
#         .\build.ps1 arm     -> libkuvaurnet-armeabi-v7a
#         .\build.ps1 x64     -> libkuvaurnet-x86_64
param([string]$Abi = "arm64")
$ErrorActionPreference = "Stop"

# Go must be on PATH first — check:
if (-not (Get-Command go -ErrorAction SilentlyContinue)) {
    Write-Host "Go not found. Install it first:" -ForegroundColor Yellow
    Write-Host "  winget install --id GoLang.Go -e" -ForegroundColor Yellow
    Write-Host "then close and reopen this terminal." -ForegroundColor Yellow
    exit 1
}
go version

# caches and module storage outside the project (kept between builds)
$tc = "C:\Users\Ali\toolchains"
New-Item -ItemType Directory -Force -Path "$tc\gocache","$tc\gomodcache","$tc\gotmp" | Out-Null
$env:GOCACHE     = "$tc\gocache"
$env:GOMODCACHE  = "$tc\gomodcache"
$env:GOTMPDIR    = "$tc\gotmp"

# Iran-friendly module proxy first (same order MLMVPN uses)
$env:GOPROXY     = "https://goproxy.cn,https://proxy.golang.org,direct"
$env:CGO_ENABLED = "0"
$env:GOOS        = "android"

switch ($Abi) {
    "arm64" { $env:GOARCH = "arm64"; $out = "libkuvaurnet-arm64-v8a" }
    "arm"   { $env:GOARCH = "arm";   $out = "libkuvaurnet-armeabi-v7a" }
    "x64"   { $env:GOARCH = "amd64"; $out = "libkuvaurnet-x86_64" }
    default { Write-Host "usage: .\build.ps1 arm64|arm|x64" -ForegroundColor Yellow; exit 1 }
}

$start = Get-Date
go build -trimpath -ldflags "-s -w -checklinkname=0" -o $out .
if ($LASTEXITCODE -ne 0) { Write-Host "BUILD FAILED" -ForegroundColor Red; exit 1 }

$secs = [int]((Get-Date) - $start).TotalSeconds
$size = "{0:N1}" -f ((Get-Item $out).Length / 1MB)
Write-Host "built $out in ${secs}s, $size MB" -ForegroundColor Green
