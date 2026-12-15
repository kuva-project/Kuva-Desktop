# PATCH 073d - URnet egress pin: stop the provider-dial loop
# Root cause: on the desktop the host tunnels through xray with /1 routes.
# The Go core's outbound provider dials followed the route table into that
# tunnel, came back through the relay and looped forever (browser dead,
# curl 000 via our own SOCKS). The SDK documents exactly this and provides
# connect.SetEgressInterfaceIndex (wireguard-windows pattern, IP_UNICAST_IF).
# Fix, two halves:
#   1) urnet/main.go  -> new -egress <ifIndex> flag calling SetEgressInterfaceIndex
#      (shipped in this zip as urnet/main.go - extracted automatically)
#   2) UrnetCoreManager -> finds the physical default-route adapter index and
#      passes -egress to the core on every spawn (-run and -locations)
# The script then rebuilds the core and copies the exe into app resources.

$ErrorActionPreference = "Stop"

function Throw-Missing($path) { throw "DIAGNOSTIC: anchor not found in $path" }

$mgrPath = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $mgrPath)) { throw "DIAGNOSTIC: $mgrPath missing - apply patch 073b first" }
$m = Get-Content $mgrPath -Raw

# --- guard: not already patched ---
if ($m -like '*PATCH 073d*') {
    Write-Host "073d: manager already patched - skipping edits"
} else {
    # 1) helper method, before fun stop()
    $a1 = "    fun stop() {"
    if (-not $m.Contains($a1)) { Throw-Missing $mgrPath }
    $helper = @'
    /** PATCH 073d: index of the physical default-route adapter (0.0.0.0/0).
     *  The Go core pins its outbound sockets to it (IP_UNICAST_IF bind via
     *  connect.SetEgressInterfaceIndex) so its provider dials escape the
     *  host's xray tunnel instead of looping back into the relay. */
    private fun physicalIfIndex(): Int? = try {
        val out = ProcessBuilder("powershell", "-NoProfile", "-Command",
            "(Get-NetRoute -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Sort-Object RouteMetric | Select-Object -First 1).InterfaceIndex")
            .redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
        out.toIntOrNull()?.takeIf { it > 0 }
    } catch (_: Exception) { null }

    fun stop() {
'@
    $m = $m.Replace($a1, $helper)

    # 2) pass -egress on the -run spawn
    $a2 = '        if (!locationJson.isNullOrBlank()) args.addAll(listOf("-country", locationJson))'
    if (-not $m.Contains($a2)) { Throw-Missing "$mgrPath (country line)" }
    $m = $m.Replace($a2, $a2 + "`r`n        // PATCH 073d: pin provider dials to the physical adapter - without this" + "`r`n" + `
        '        // they follow the /1 routes into the xray tunnel and loop forever.' + "`r`n" + `
        '        physicalIfIndex()?.let { args.addAll(listOf("-egress", it.toString())) }')

    # 3) pass -egress on the -locations spawn
    $a3 = @'
            val p = ProcessBuilder(listOf(bin.absolutePath,
                "-locations", "-state", stateDir(context).absolutePath,
                "-account", accountFile(context).absolutePath))
                .redirectErrorStream(true).start()
'@
    if (-not $m.Contains($a3)) { Throw-Missing "$mgrPath (locations spawn)" }
    $r3 = @'
            val locArgs = mutableListOf(bin.absolutePath,
                "-locations", "-state", stateDir(context).absolutePath,
                "-account", accountFile(context).absolutePath)
            physicalIfIndex()?.let { locArgs.addAll(listOf("-egress", it.toString())) }
            val p = ProcessBuilder(locArgs)
                .redirectErrorStream(true).start()
'@
    $m = $m.Replace($a3, $r3)

    Set-Content -Path $mgrPath -Value $m -NoNewline -Encoding UTF8
    Write-Host "073d: UrnetCoreManager patched (egress detection + flag)"
}

# --- rebuild the core with the patched main.go ---
Write-Host "073d: rebuilding kuva-urnet-win.exe ..."
Push-Location urnet
try { & .\build-win.ps1 } finally { Pop-Location }

$src = "urnet\kuva-urnet-win.exe"
$dstDir = "composeApp\src\jvmMain\resources\engines\urnet"
$dst = Join-Path $dstDir "kuva-urnet-win.exe"
if (-not (Test-Path $src)) { throw "DIAGNOSTIC: $src missing after build" }
New-Item -ItemType Directory -Force -Path $dstDir | Out-Null
Copy-Item $src $dst -Force
Write-Host "073d: exe copied to $dst"
Write-Host "next: restart the app, pick URnetwork, connect"
