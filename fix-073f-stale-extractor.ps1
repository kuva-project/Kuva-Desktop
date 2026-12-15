# PATCH 073f - stale extracted engines shadow the bundled ones
# The 053-y self-extractor skipped existing files forever ("if (dst.exists())
# continue"), so the pre-073d urnet core (no -egress flag) at
# ~/.kuva-vpn/engines/urnet kept being chosen by EngineDirs after the core
# was rebuilt -> "flag provided but not defined: -egress" -> the process
# died at spawn -> "urnet failed" inside the app, while the manual run of
# the fresh exe worked. Fix: overwrite when the extracted copy's size
# differs from the bundled resource (no manual cleanup needed).

$ErrorActionPreference = "Stop"

$path = "composeApp\src\jvmMain\kotlin\com\kuva\desktop\Main.kt"
if (-not (Test-Path $path)) { throw "DIAGNOSTIC: $path missing" }
$m = Get-Content $path -Raw

if ($m -like '*PATCH 073f*') {
    Write-Host "073f: already patched - skipping"
    return
}

$old = @'
        for (n in names) {
            val dst = File(engRoot, n)
            if (dst.exists()) continue
            val src = Thread.currentThread().contextClassLoader
                .getResourceAsStream("engines/$n") ?: continue
            dst.parentFile.mkdirs()
            src.use { i -> dst.outputStream().use { i.copyTo(it) } }
            if (n.endsWith(".exe")) dst.setExecutable(true)
        }
'@
$new = @'
        for (n in names) {
            val dst = File(engRoot, n)
            val src = Thread.currentThread().contextClassLoader
                .getResourceAsStream("engines/$n") ?: continue
            // PATCH 073f: a stale extracted binary used to shadow the bundled
            // one forever (the pre-egress urnet core choked on the new -egress
            // flag and the engine reported "urnet failed" while the fresh exe
            // worked fine by hand). Overwrite when sizes differ.
            val bytes = src.use { it.readBytes() }
            if (!dst.exists() || dst.length() != bytes.size.toLong()) {
                dst.parentFile.mkdirs()
                dst.writeBytes(bytes)
                if (n.endsWith(".exe")) dst.setExecutable(true)
            }
        }
'@
if (-not $m.Contains($old)) { throw "DIAGNOSTIC: extractor block anchor not found in Main.kt" }
$m = $m.Replace($old, $new)
Set-Content -Path $path -Value $m -NoNewline -Encoding UTF8
Write-Host "073f: extractor now overwrites stale engines - done"
