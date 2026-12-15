# PATCH 068b - one missing comma in the 068 insertAll fix
# 068 replaced VALUES(?,$INSERT_ALL_PH) with VALUES(? + PH.substring(1).
# PH.substring(1) starts with "?", so the SQL became VALUES(??,?,?,...)
# - two adjacent placeholders with no comma -> near "?": syntax error.
# Fix: VALUES(?, + PH.substring(1) = VALUES(?,?,...,?) exactly 37 marks.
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
Copy-Item $dao "$dao.bak-068b-$stamp"
$t = Read-Norm $dao

$anchorA = @'
        db.conn.prepareStatement("INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?" + INSERT_ALL_PH.substring(1)).use { ps ->
'@

$anchorR = @'
        db.conn.prepareStatement("INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?," + INSERT_ALL_PH.substring(1)).use { ps ->
'@

if ($t.IndexOf($anchorA, [System.StringComparison]::Ordinal) -lt 0) {
  throw "ANCHOR NOT FOUND (068 prepareStatement line - was 068 applied?)"
}
$t = $t.Replace($anchorA, $anchorR)
Write-Norm $dao $t
Write-Host "OK edit 1: comma added -> VALUES(?,?,...,?)"

Write-Host ""
Write-Host "PATCH 068b applied."
Write-Host "backup: DesktopDaos.kt.bak-068b-$stamp"
Write-Host "--- test ---"
Write-Host "  1) .\gradlew.bat :composeApp:run"
Write-Host "  2) run the free-config search"
Write-Host "  3) expect [067] dedupe line with imported>0 and NO SQLiteException"
