# PATCH 069b - insertAll id=0 replaces the same row (retry, small anchors)
# 069 failed: its big-block anchor missed because patch 068 inserted
# comment lines inside insertAll. This retry uses three SMALL anchors:
#   1) prepareStatement(...VALUES(?,...) line  -> dropped
#   2) profiles.forEach { p ->                 -> promoted to top level
#   3) bind(ps, p, withId = true)              -> withId = p.id != 0L
# The tail of the block (executeUpdate / generatedKeys / braces) keeps
# its exact indentation, so brace counts stay balanced. New rows (id==0)
# get an id-free INSERT so autoincrement assigns real ids; previously
# every id=0 row REPLACED the same row -> 50 imported left only 1 alive.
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
Copy-Item $dao "$dao.bak-069b-$stamp"
$t = Read-Norm $dao

# sanity: 068b state must be present, 069 must NOT be applied
$mark068b = 'VALUES(?," + INSERT_ALL_PH.substring(1))'
$mark069  = 'sqlNoId'
if ($t.IndexOf($mark068b, [System.StringComparison]::Ordinal) -lt 0) {
  throw "068b state not found - apply fix-068b first"
}
if ($t.IndexOf($mark069, [System.StringComparison]::Ordinal) -ge 0) {
  throw "069/069b already applied - nothing to do"
}

$headA = @'
        db.conn.prepareStatement("INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?," + INSERT_ALL_PH.substring(1)).use { ps ->
            profiles.forEach { p ->
                bind(ps, p, withId = true)
'@

$headR = @'
        // PATCH 069b: search results carry id=0. INSERT OR REPLACE with an
        // explicit id=0 REPLACED the same row on every insert - a 50-config
        // batch left exactly ONE row (id=0, the last config). New rows omit
        // the id column so SQLite autoincrement assigns a real id.
        profiles.forEach { p ->
            val sql = if (p.id == 0L)
                "INSERT OR REPLACE INTO profiles ($INSERT_ALL_COLUMNS) VALUES$INSERT_ALL_PH"
            else
                "INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?," + INSERT_ALL_PH.substring(1)
            db.conn.prepareStatement(sql).use { ps ->
                bind(ps, p, withId = p.id != 0L)
'@

if ($t.IndexOf($headA, [System.StringComparison]::Ordinal) -lt 0) {
  throw "ANCHOR NOT FOUND (insertAll head - paste the insertAll body for inspection)"
}
$t = $t.Replace($headA, $headR)
Write-Norm $dao $t
Write-Host "OK: insertAll now omits the id column for id==0 rows (069b)"

Write-Host ""
Write-Host "PATCH 069b applied."
Write-Host "backup: DesktopDaos.kt.bak-069b-$stamp"
Write-Host "--- test ---"
Write-Host "  1) .\gradlew.bat :composeApp:run"
Write-Host "  2) run the free-config search - the list must show ALL configs"
Write-Host "  3) db: SELECT COUNT(*) FROM profiles WHERE scope='FREE';  == imported"
