# 073z12b: repair 073z12 - the Windows path inside the Kotlin string used
# single backslashes (\cache \logs \v6err) which Kotlin reads as invalid
# escapes ("Unsupported escape sequence" x4 at line 166). Double them.
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z12b: file not found" }
$raw = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)

$bad  = '\$env:USERPROFILE\.kuva-vpn\cache\logs\v6err.txt'
$good = '\$env:USERPROFILE\\.kuva-vpn\\cache\\logs\\v6err.txt'
if ($raw.Contains($good)) { Write-Host "073z12b: already repaired"; exit 0 }
if (-not $raw.Contains($bad)) { throw "073z12b: broken path not found" }
$raw = $raw.Replace($bad, $good)

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, $raw, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073z12b: path escapes fixed - rebuild: .\gradlew.bat :composeApp:run"
