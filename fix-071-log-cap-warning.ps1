# PATCH 071 - xray_error.log cap (10MB rotate) + core loglevel warning
# xray_error.log reached ~440MB: (a) core logs at "info", (b) nothing
# ever rotates the file. Two-layer fix:
#   1) Options.logLevel default "info" -> "warning" (real errors still
#      logged; debug temporarily revertable when needed)
#   2) before every LIVE core spawn, if xray_error.log > 10MB -> rotate
#      to xray_error.old (previous .old deleted). Runs only before the
#      process opens the file, so a live session is never touched. The
#      log path is read from the config JSON itself (no hardcoded dir).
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

# ---------- edit 1: default loglevel ----------
$bld = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\config\XrayConfigBuilder.kt"
if (-not (Test-Path $bld)) { throw "missing: $bld" }
Copy-Item $bld "$bld.bak-071-$stamp"
$b = Read-Norm $bld

$llA = '        val logLevel: String = "info",'
$llR = '        val logLevel: String = "warning",   // PATCH 071: "info" grew xray_error.log to 440MB'
if ($b.IndexOf($llA, [System.StringComparison]::Ordinal) -lt 0) {
  if ($b.IndexOf('val logLevel: String = "warning"', [System.StringComparison]::Ordinal) -ge 0) {
    Write-Host "SKIP edit 1: loglevel already warning"
  } else { throw "ANCHOR NOT FOUND (logLevel default)" }
} else {
  $b = $b.Replace($llA, $llR)
  Write-Norm $bld $b
  Write-Host "OK edit 1: Options.logLevel default -> warning"
}

# ---------- edit 2: cap before live core spawn ----------
$mgr = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\XrayCoreManager.kt"
if (-not (Test-Path $mgr)) { throw "missing: $mgr" }
Copy-Item $mgr "$mgr.bak-071-$stamp"
$m = Read-Norm $mgr

if ($m.IndexOf("PATCH 071", [System.StringComparison]::Ordinal) -ge 0) {
  throw "071 already applied in XrayCoreManager - nothing to do"
}

$spawnA = @'
    override fun startLoop(config: String, assets: Long): Long = try {
        val bin = EngineDirs.xrayBinary() ?: return -1L
        val cfg = File.createTempFile("kuva_live_", ".json").apply { writeText(config) }
'@

$spawnR = @'
    override fun startLoop(config: String, assets: Long): Long = try {
        val bin = EngineDirs.xrayBinary() ?: return -1L
        // PATCH 071: cap xray_error.log BEFORE the core opens it. If it grew
        // past 10MB, rotate to .old (previous .old deleted). Only runs before
        // spawn so a live session's open file handle is never touched. The
        // path is read from the config JSON (log.error), not hardcoded.
        runCatching {
            val errPath = org.json.JSONObject(config)
                .optJSONObject("log")?.optString("error").orEmpty()
            if (errPath.isNotEmpty()) {
                val f = java.io.File(errPath)
                if (f.isFile && f.length() > 10L * 1024 * 1024) {
                    val old = java.io.File(f.parentFile, f.name + ".old")
                    old.delete()
                    if (f.renameTo(old)) println("[KUVA-DESKTOP][071] rotated ${f.name} -> ${old.name} (${"%.1f".format(old.length() / 1048576.0)} MB)")
                }
            }
        }
        val cfg = File.createTempFile("kuva_live_", ".json").apply { writeText(config) }
'@

if ($m.IndexOf($spawnA, [System.StringComparison]::Ordinal) -lt 0) {
  throw "ANCHOR NOT FOUND (startLoop head - paste XrayCoreManager.kt around startLoop)"
}
$m = $m.Replace($spawnA, $spawnR)
Write-Norm $mgr $m
Write-Host "OK edit 2: 10MB rotate before live core spawn"

Write-Host ""
Write-Host "PATCH 071 applied."
Write-Host "backups: *.bak-071-$stamp"
Write-Host "--- test ---"
Write-Host "  1) .\gradlew.bat :composeApp:run  (banner build 070a)"
Write-Host "  2) connect; check logs dir: xray_error.log should start small,"
Write-Host "     and after a next restart with >10MB you should see the [071] rotate line"
