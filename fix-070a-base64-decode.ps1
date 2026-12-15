# PATCH 070a - auto-decode BASE64 source bodies (Au1rxx parity with Android)
# TestDiscovery proved Au1rxx returns a base64 blob -> found=0 on desktop
# (line-by-line scan filters everything out: no "://" in a base64 blob).
# Android already decodes these sources; desktop never did. Fix: if the
# fetched body has no link scheme at all and its charset is pure base64,
# MIME-decode it ONCE before the line scan. Console line [070] shows it.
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

$eng = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\discovery\ConfigDiscoveryEngine.kt"
if (-not (Test-Path $eng)) { throw "missing: $eng" }
Copy-Item $eng "$eng.bak-070a-$stamp"
$t = Read-Norm $eng

# sanity: 070a not already applied
if ($t.IndexOf("looksBase64", [System.StringComparison]::Ordinal) -ge 0) {
  throw "070a already applied - nothing to do"
}

$anchorA = @'
            }.replace(Regex("&amp;", RegexOption.IGNORE_CASE), "&")
            var scanned = 0
'@

$anchorR = @'
            }.replace(Regex("&amp;", RegexOption.IGNORE_CASE), "&")
            // PATCH 070a: several catalog sources (Au1rxx, ...) publish ONE
            // base64 blob instead of plain links. A base64 body has no "://"
            // so the line scan filtered it out and the source returned 0
            // (Android decodes these; desktop never did). If the body carries
            // no link scheme and its charset is pure base64, decode ONCE.
            val looksBase64 = !raw.contains("://") &&
                raw.length > 64 &&
                raw.all { it.isWhitespace() || it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }
            val rawLines: String = if (looksBase64) {
                println("[KUVA-DESKTOP][070a] base64 body (${raw.length} chars) - decoding")
                runCatching { String(java.util.Base64.getMimeDecoder().decode(raw)) }.getOrDefault(raw)
            } else raw
            var scanned = 0
'@

if ($t.IndexOf($anchorA, [System.StringComparison]::Ordinal) -lt 0) {
  throw "ANCHOR NOT FOUND (fetch/unescape tail - paste the area around 'var scanned = 0')"
}
$t = $t.Replace($anchorA, $anchorR)

$linesA = @'
            val lines = raw.lineSequence()
'@

$linesR = @'
            val lines = rawLines.lineSequence()
'@

if ($t.IndexOf($linesA, [System.StringComparison]::Ordinal) -lt 0) {
  throw "ANCHOR NOT FOUND (lineSequence line)"
}
$t = $t.Replace($linesA, $linesR)

Write-Norm $eng $t
Write-Host "OK edit 1: base64 auto-decode before the line scan"
Write-Host "OK edit 2: line scan now reads the (maybe decoded) body"

Write-Host ""
Write-Host "PATCH 070a applied."
Write-Host "backup: ConfigDiscoveryEngine.kt.bak-070a-$stamp"
Write-Host "--- test ---"
Write-Host "  1) select source [4] Au1rxx, run the search"
Write-Host "  2) expect console: [070a] base64 body (...) - decoding, then found>0"
