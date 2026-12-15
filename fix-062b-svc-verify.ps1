# Kuva-Desktop PATCH 062-b: svc-only follow-up (TunManager edits already
# applied by fix-062). Root cause of the 0-match: in KuvaVpnService.kt the
# embedded PowerShell variables are BACKSLASH-ESCAPED inside the Kotlin
# string ("\$i"), so the anchors must carry the backslash too.
$ErrorActionPreference = 'Stop'
$root = Get-Location
$svcFile = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $svcFile)) { throw "KuvaVpnService.kt not found" }
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$enc = New-Object System.Text.UTF8Encoding($false)
Copy-Item $svcFile "$svcFile.bak-062b-$ts" -Force
$text = [System.IO.File]::ReadAllText($svcFile).Replace("`r`n", "`n")

$e1 = '\$i -lt 10; \$i++'
$e2 = 'Start-Sleep -Milliseconds 500 }; if (-not \$free)'
$c1 = ([regex]::Matches($text, [regex]::Escape($e1))).Count
$c2 = ([regex]::Matches($text, [regex]::Escape($e2))).Count
if ($c1 -ne 1) { throw "svc anchor 1 found $c1 times, expected 1" }
if ($c2 -ne 1) { throw "svc anchor 2 found $c2 times, expected 1" }
$text = $text.Replace($e1, '\$i -lt 20; \$i++').Replace($e2, 'Start-Sleep -Milliseconds 250 }; if (-not \$free)')
[System.IO.File]::WriteAllText($svcFile, $text, $enc)
Write-Host "PATCH 062-b applied: port-free verify polls 20x250ms"
Write-Host "backup: KuvaVpnService.kt.bak-062b-$ts"
Write-Host "--- verify ---"
Select-String -Path $svcFile -SimpleMatch '\$i -lt 20' | ForEach-Object { "{0}: {1}" -f $_.LineNumber, $_.Line.Trim() }
