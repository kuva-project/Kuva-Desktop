# PATCH 069 - insertAll id=0 replaced the same row N times
# Symptom: [067] dedupe imported=50, but the db has exactly ONE FREE row
# with id=0. Cause: search profiles carry id=0; insertAll bound that 0
# into the explicit id column of INSERT OR REPLACE, so every row replaced
# the previous id=0 row - only the last config survived. Fix: when
# id==0, omit the id column entirely (autoincrement assigns a real id);
# the with-id SQL stays for genuine re-inserts with a known id.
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
Copy-Item $dao "$dao.bak-069-$stamp"
$t = Read-Norm $dao

$anchorA = @'
    override suspend fun insertAll(profiles: List<ProfileEntity>): List<Long> = withContext(Dispatchers.IO) {
        val ids = mutableListOf<Long>()
        db.conn.prepareStatement("INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?," + INSERT_ALL_PH.substring(1)).use { ps ->
            profiles.forEach { p ->
                bind(ps, p, withId = true)
                ps.executeUpdate()
                ps.generatedKeys.use { rs -> ids.add(if (rs.next()) rs.getLong(1) else 0L) }
            }
        }
        ids
    }
'@

$anchorR = @'
    override suspend fun insertAll(profiles: List<ProfileEntity>): List<Long> = withContext(Dispatchers.IO) {
        val ids = mutableListOf<Long>()
        // PATCH 069: search results carry id=0. INSERT OR REPLACE with an
        // explicit id=0 REPLACED the same row on every insert - a 50-config
        // batch left exactly ONE row (the last one) with id=0. New rows
        // (id==0) must omit the id column so SQLite autoincrement assigns
        // a real id; the with-id SQL stays for known-id re-inserts.
        val sqlNoId = "INSERT OR REPLACE INTO profiles ($INSERT_ALL_COLUMNS) VALUES$INSERT_ALL_PH"
        val sqlWithId = "INSERT OR REPLACE INTO profiles (id,$INSERT_ALL_COLUMNS) VALUES(?," + INSERT_ALL_PH.substring(1)
        profiles.forEach { p ->
            val isNew = p.id == 0L
            db.conn.prepareStatement(if (isNew) sqlNoId else sqlWithId).use { ps ->
                bind(ps, p, withId = !isNew)
                ps.executeUpdate()
                ps.generatedKeys.use { rs -> ids.add(if (rs.next()) rs.getLong(1) else 0L) }
            }
        }
        ids
    }
'@

if ($t.IndexOf($anchorA, [System.StringComparison]::Ordinal) -lt 0) {
  throw "ANCHOR NOT FOUND (insertAll body - is 068b applied?)"
}
$t = $t.Replace($anchorA, $anchorR)
Write-Norm $dao $t
Write-Host "OK edit 1: insertAll omits id column for id==0 rows"

Write-Host ""
Write-Host "PATCH 069 applied."
Write-Host "backup: DesktopDaos.kt.bak-069-$stamp"
Write-Host "--- test ---"
Write-Host "  1) .\gradlew.bat :composeApp:run"
Write-Host "  2) run the free-config search"
Write-Host "  3) the search list must now show ALL imported configs (not 1)"
Write-Host "  4) db check: SELECT COUNT(*) FROM profiles WHERE scope='FREE';  -> should equal imported"
