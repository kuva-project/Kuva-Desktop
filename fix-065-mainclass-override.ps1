# Kuva-Desktop PATCH 065: allow -PmainClass override for diagnostics runs
# The composeApp run task has mainClass hardcoded to com.kuva.desktop.MainKt,
# so "gradlew :composeApp:run -PmainClass=...TestDiscoveryKt" silently opened
# the GUI instead of the diagnostic. After this patch:
#   normal run:  gradlew :composeApp:run                       (unchanged)
#   diagnostic:  gradlew :composeApp:run "-PmainClass=com.kuva.vpn.core.discovery.TestDiscoveryKt"
$ErrorActionPreference = 'Stop'
$root = Get-Location
$f = Join-Path $root "composeApp\build.gradle.kts"
if (-not (Test-Path $f)) { throw "build.gradle.kts not found: $f" }
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$enc = New-Object System.Text.UTF8Encoding($false)
Copy-Item $f "$f.bak-065-$ts" -Force
$text = [System.IO.File]::ReadAllText($f).Replace("`r`n", "`n")

$old = 'mainClass = "com.kuva.desktop.MainKt"'
$new = 'mainClass = (findProperty("mainClass") as String?) ?: "com.kuva.desktop.MainKt"  // PATCH 065: -PmainClass override for diagnostics'

$c = ([regex]::Matches($text, [regex]::Escape($old))).Count
if ($c -ne 1) {
    Write-Host "DIAGNOSTIC: lines containing 'mainClass':"
    ($text -split "`n") | Select-String -SimpleMatch "mainClass" |
        ForEach-Object { Write-Host ("  L" + $_.LineNumber + ": " + $_.Line.Trim()) }
    throw "anchor found $c times, expected 1 - see DIAGNOSTIC above"
}
$text = $text.Replace($old, $new)
[System.IO.File]::WriteAllText($f, $text, $enc)
Write-Host "PATCH 065 applied: -PmainClass override enabled in composeApp run task"
Write-Host "backup: build.gradle.kts.bak-065-$ts"
Write-Host "--- run the diagnostic ---"
Write-Host '.\gradlew.bat ":composeApp:run" "-PmainClass=com.kuva.vpn.core.discovery.TestDiscoveryKt"'
