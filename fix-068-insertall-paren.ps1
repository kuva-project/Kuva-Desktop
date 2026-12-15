# PATCH 068 - insertAll nested-parenthesis SQL bug (free-config import dead)
# Root cause: INSERT_ALL_PH already carries its own parentheses "(?,?,...)".
# insertAll built VALUES(?,$INSERT_ALL_PH) -> VALUES(?,(?,?,...,?)). SQLite
# parses the inner paren group as ONE row-value, so prepare saw 2 values
# for 37 columns and EVERY batched import threw SQLITE_ERROR. Single
# insert() used VALUES$INSERT_ALL_PH (no extra parens) and worked - that
# is why the 31 manual PERSONAL rows existed while the free-config search
# never imported a single config. Fix: drop the leading paren of PH
# instead of wrapping it: VALUES(? + PH.substring(1)) = 37 placeholders.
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

$dao = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\data\db\DesktopDaos.kt"
if (-not (Test-Path $dao)) { throw "missing: $dao" }
Copy-Item $dao "$dao.bak-068-$stamp"
$t = Read-Norm $dao

$anchorA = @'
        db.conn.prepareStatement("INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?,$INSERT_ALL_PH)").use { ps ->
'@

$anchorR = @'
        // PATCH 068: INSERT_ALL_PH already carries its own parentheses, so
        // the old VALUES(?,$INSERT_ALL_PH) produced VALUES(?,(?,?,...)) -
        // SQLite parsed the nested row-value as ONE value -> "2 values for
        // 37 columns" on every batched import (the whole free-config search
        // died at insert). Drop the leading paren instead of wrapping.
        db.conn.prepareStatement("INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?" + INSERT_ALL_PH.substring(1)).use { ps ->
'@

if ($t.IndexOf($anchorA, [System.StringComparison]::Ordinal) -lt 0) {
  throw "ANCHOR NOT FOUND (insertAll prepare line)"
}
$t = $t.Replace($anchorA, $anchorR)
Write-Norm $dao $t
Write-Host "OK edit 1: insertAll VALUES(?,...) - nested paren removed"

Write-Host ""
Write-Host "PATCH 068 applied."
Write-Host "backup: DesktopDaos.kt.bak-068-$stamp"
Write-Host "--- test ---"
Write-Host "  1) .\gradlew.bat :composeApp:run"
Write-Host "  2) connect VPN, run the free-config search"
Write-Host "  3) expect: [067] per-source lines + dedupe imported>0, no SQLITE_ERROR"
