# PATCH 070c - build banner bump 067b -> 070a
# Fresh-binary proof: first console line must reflect the newest patch.
# Carries: 067 tunnel ports, 067b entry logs, 068/068b insertAll paren,
# 069b id=0 autoincrement, 070a base64 decode.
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

$main = Get-ChildItem (Join-Path $root "composeApp\src\jvmMain") -Recurse -Filter "Main.kt" |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $main) { throw "Main.kt not found under jvmMain" }
Copy-Item $main "$main.bak-070c-$stamp"
$t = Read-Norm $main

if ($t.IndexOf("build 070a", [System.StringComparison]::Ordinal) -ge 0) {
  throw "banner already 070a - nothing to do"
}
$marker = "[KUVA-DESKTOP] build 067b"
$idx = $t.IndexOf($marker, [System.StringComparison]::Ordinal)
if ($idx -lt 0) { throw "ANCHOR NOT FOUND (banner 'build 067b' - paste Main.kt line 47 area)" }
$t = $t.Remove($idx, $marker.Length).Insert($idx, "[KUVA-DESKTOP] build 070a")
Write-Norm $main $t
Write-Host "OK: build banner 067b -> 070a"
Write-Host "backup: Main.kt.bak-070c-$stamp"
Write-Host "--- test ---"
Write-Host "  .\gradlew.bat :composeApp:run   -> first line must read: build 070a"
