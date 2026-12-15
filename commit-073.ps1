# commit-073.ps1 v3: sync the stale repo (059-071) with the working dir,
# then commit the 073 series. Repo copy = D:\My Project\Kuva-Desktop-Repo
# (working dir has no .git). Excludes build/log/jdk artifacts AND
# gradle.properties (machine-specific jdk path - never committed).
param(
    [string]$Work = "D:\My Project\Kuva-Desktop",
    [string]$Repo = "D:\My Project\Kuva-Desktop-Repo"
)
$ErrorActionPreference = "Stop"
if (-not (Test-Path (Join-Path $Repo ".git"))) { throw "commit-073: not a git repo: $Repo" }

Write-Host "=== repo HEAD (before) ==="
git -C $Repo log --oneline -1

Write-Host "=== sync: robocopy work -> repo (mirror, artifacts excluded) ==="
# /MIR mirrors; XD/XF keep junk out. rc<=7 is success for robocopy.
robocopy $Work $Repo /MIR /XD build .gradle .kotlin ".git" "Kuva Desktop" logs `
    /XF "*.log" build_log.txt hs_err_pid*.mdmp /NFL /NDL /NJH /NJS
if ($LASTEXITCODE -ge 8) { throw "commit-073: robocopy failed rc=$LASTEXITCODE" }
Write-Host "sync done (rc=$LASTEXITCODE)"

Write-Host "=== status after sync ==="
git -C $Repo status --short | Select-Object -First 40

git -C $Repo add -A
git -C $Repo reset -q -- gradle.properties "*.log" 2>$null

Write-Host "=== staged summary ==="
git -C $Repo diff --cached --stat | Select-Object -Last 15

$msg = @"
073 series: URnet engine hardening + dashboard completion

- strict exit-country pin: base64 -location-b64 transport (ProcessBuilder
  Windows quote mangling killed the old flag), strict.go discovery wrapper,
  v4-only egress pin (SetEgressInterfaceIndex(idx,0), 073s)
- dashboard: bundled CountryFlag PNGs (chip + country list + exit card),
  ALL-CAPS country name fix, live Download/Upload via core stats deltas
  (073x3+073z8 collector urnet path), real-RTT ping via relay SOCKS (073z9)
- core: provider window target 24 (073w6/z8), pristine 062 spawn restored
  after z10/z12 diag experiments, IPv6 session guard (053-q) verified live
  (binding False mid-session)
- build banner 070a -> 073
"@

git -C $Repo commit -m $msg
Write-Host "=== last commit ==="
git -C $Repo log --oneline -1
Write-Host "commit-073: DONE - push with:"
Write-Host "commit-073: git -C '$Repo' push"
