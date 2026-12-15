# PATCH 073 - real URnetwork engine on desktop (part 1: wiring)
# The Go core kuva-urnet-win.exe is built and smoke-tested (account create
# works). This patch wires it end to end:
#   Main.kt            053-y self-extractor ships engines/urnet/kuva-urnet-win.exe
#   EngineDirs         urnetBinary() like xrayBinary()
#   UrnetCoreManager   real implementation: auto -create on first connect,
#                      -run -socks, [ur] line parsing, -locations countries
#   XrayConfigBuilder  Options.relaySocksPort -> relay outbound FIRST (default)
#   KuvaVpnService     engineMode=="urnet" branch: start core, wait providers,
#                      xray keeps the TUN with a relay outbound; stopCore kills it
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
function Backup([string]$full) { Copy-Item $full "$full.bak-073-$stamp" }

# ---------- edit 1: Main.kt self-extractor list ----------
$main = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\desktop\Main.kt"
if (-not (Test-Path $main)) { throw "missing: $main" }
Backup $main
$m = Read-Norm $main
if ($m.IndexOf("urnet/kuva-urnet-win.exe", [System.StringComparison]::Ordinal) -ge 0) {
  Write-Host "SKIP edit 1: Main.kt already lists the urnet core"
} else {
  $namesA = @'
            "tun/tun2socks.exe", "tun/wintun.dll",
        )
'@
  $namesR = @'
            "tun/tun2socks.exe", "tun/wintun.dll",
            "urnet/kuva-urnet-win.exe",
        )
'@
  if ($m.IndexOf($namesA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (Main.kt names list)" }
  $m = $m.Replace($namesA, $namesR)
  Write-Norm $main $m
  Write-Host "OK edit 1: extractor ships engines/urnet/kuva-urnet-win.exe"
}

# ---------- edit 2: EngineDirs.urnetBinary() ----------
$ed = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\EngineDirs.kt"
if (-not (Test-Path $ed)) { throw "missing: $ed" }
Backup $ed
$e = Read-Norm $ed
if ($e.IndexOf("fun urnetBinary", [System.StringComparison]::Ordinal) -ge 0) {
  Write-Host "SKIP edit 2: urnetBinary already present"
} else {
  $xA = @'
    fun xrayBinary(): File? = candidates.firstOrNull {
        it.exists() && (it.canExecute() || it.setExecutable(true))
    }
}
'@
  $xR = @'
    fun xrayBinary(): File? = candidates.firstOrNull {
        it.exists() && (it.canExecute() || it.setExecutable(true))
    }

    // PATCH 073: same search pattern for the URnetwork Go core.
    fun urnetBinary(): File? {
        val cwd = File("").absoluteFile
        val home = File(System.getProperty("user.home"), ".kuva-vpn/engines/urnet")
        val dirs = mutableListOf(
            File("engines/urnet"), File(cwd, "engines/urnet"),
            File(cwd.parentFile, "engines/urnet"), home,
        )
        System.getProperty("compose.application.resources.dir")?.let { r ->
            File(r).takeIf { it.exists() }?.walk()?.maxDepth(4)
                ?.filter { it.isDirectory && it.name == "urnet" }
                ?.forEach { dirs.add(it) }
        }
        val names = listOf("kuva-urnet-win.exe", "kuva-urnet")
        return dirs.flatMap { d -> names.map { File(d, it) } }.firstOrNull {
            it.exists() && (it.canExecute() || it.setExecutable(true))
        }
    }
}
'@
  if ($e.IndexOf($xA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (EngineDirs xrayBinary tail)" }
  $e = $e.Replace($xA, $xR)
  Write-Norm $ed $e
  Write-Host "OK edit 2: EngineDirs.urnetBinary()"
}

Write-Host "OK so far - manager rewrite, builder and service edits follow in fix-073b"
