# PATCH 073c - engine dispatch: "urnet" rides the URnetwork core
# KuvaVpnService.startVpn currently ALWAYS starts xray with the profile's
# own outbound. This patch adds the first real engine dispatch on desktop:
#   engineMode == "urnet" -> start the URnetwork Go core (local SOCKS on
#   socksPort+40), build the xray config with a relay outbound FIRST (so
#   every connection dials through URnetwork providers), keep xray as the
#   TUN owner. stopCore also kills the URnet child process.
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

# ---------- edit 1: Options.relaySocksPort ----------
$bld = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\config\XrayConfigBuilder.kt"
if (-not (Test-Path $bld)) { throw "missing: $bld" }
Copy-Item $bld "$bld.bak-073c-$stamp"
$b = Read-Norm $bld

if ($b.IndexOf("relaySocksPort", [System.StringComparison]::Ordinal) -ge 0) {
  Write-Host "SKIP edit 1: relaySocksPort already present"
} else {
  $optA = '        val statsApiPort: Int = 0,'
  $optR = @'
        val statsApiPort: Int = 0,
        // PATCH 073: >0 = relay mode - the FIRST outbound becomes a socks
        // client to the engine core's local SOCKS (e.g. URnetwork), so every
        // connection dials through that engine instead of the profile.
        val relaySocksPort: Int = 0,
'@
  if ($b.IndexOf($optA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (Options statsApiPort)" }
  $b = $b.Replace($optA, $optR)
  Write-Host "OK edit 1: Options.relaySocksPort added"
}

# ---------- edit 2: relay outbound FIRST ----------
$outA = @'
        val obs = JSONArray()
        obs.put(buildOutbound(profile))
'@

$outR = @'
        val obs = JSONArray()
        // PATCH 073: relay mode - first outbound = default route in xray.
        if (opts.relaySocksPort > 0) {
            obs.put(JSONObject()
                .put("tag", "relay")
                .put("protocol", "socks")
                .put("settings", JSONObject().put("servers", JSONArray()
                    .put(JSONObject().put("address", "127.0.0.1").put("port", opts.relaySocksPort)))))
        }
        obs.put(buildOutbound(profile))
'@

if ($b.IndexOf($outA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (outbound section)" }
$b = $b.Replace($outA, $outR)
Write-Host "OK edit 2: relay outbound first when relaySocksPort > 0"
Write-Norm $bld $b

# ---------- edit 3+4+5: KuvaVpnService ----------
$svc = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $svc)) { throw "missing: $svc" }
Copy-Item $svc "$svc.bak-073c-$stamp"
$v = Read-Norm $svc

if ($v.IndexOf("startUrnetsRelayVpn", [System.StringComparison]::Ordinal) -ge 0) {
  throw "073c already applied in KuvaVpnService - nothing to do"
}

# edit 3: dispatch inside startVpn (after stale-core kill, before xray bind)
$dispA = @'
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            connectionRepo.setState(ConnectionState.Error("xray binary not found in engines/xray/"))
            return
        }
'@

$dispR = @'
        // PATCH 073: engine dispatch - "urnet" starts the URnetwork core and
        // xray keeps the TUN relaying to it; other modes stay classic xray.
        if (s.engineMode == "urnet") return startUrnetsRelayVpn(profile)
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            connectionRepo.setState(ConnectionState.Error("xray binary not found in engines/xray/"))
            return
        }
'@

if ($v.IndexOf($dispA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (startVpn xrayBinary block)" }
$v = $v.Replace($dispA, $dispR)
Write-Host "OK edit 3: engine dispatch in startVpn"

# edit 4: the urnet path, inserted before startCounterProxy
$fnA = '    private fun startCounterProxy(extSocks: Int, coreSocks: Int, extHttp: Int, coreHttp: Int) {'

$fnR = @'
    // PATCH 073: URnetwork engine path - the Go core serves a local SOCKS
    // (socksPort+40) whose connections dial through URnetwork providers;
    // xray stays the TUN owner and relays everything to that port.
    private fun startUrnetsRelayVpn(profile: Profile) {
        val s = settings.current
        val urnet = com.kuva.vpn.di.DesktopGraph.graph.urnet
        val bin = EngineDirs.xrayBinary()
        if (bin == null) {
            connectionRepo.setState(ConnectionState.Error("xray binary not found in engines/xray/"))
            return
        }
        if (EngineDirs.urnetBinary() == null) {
            connectionRepo.setState(ConnectionState.Error("urnet core not found in engines/urnet/"))
            return
        }
        val relayPort = s.socksPort + 40
        com.kuva.vpn.core.engine.CoreLogStore.append(
            android.content.Context(), "[urnet] starting core, local socks $relayPort")
        if (!urnet.start(android.content.Context(), relayPort)) {
            connectionRepo.setState(ConnectionState.Error(
                "URnetwork core failed: " + (urnet.lastError ?: "unknown")))
            notifier.notifyError("urnet core failed")
            return
        }
        urnet.onExited = {
            com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "[urnet] core exited")
        }
        if (!urnet.awaitSocksReady(90_000)) {
            urnet.stop()
            connectionRepo.setState(ConnectionState.Error(
                "URnetwork core did not become ready: " + (urnet.lastError ?: "timeout")))
            notifier.notifyError("urnet failed")
            return
        }
        var tunDev: String? = null; var tunIp: String? = null
        if (s.desktopTun) { val p = tunManager.planTun(); tunDev = p.first; tunIp = p.second }
        val cfg = XrayConfigBuilder.build(
            profile,
            XrayConfigBuilder.Options(
                tunDevice = tunDev, tunIp = tunIp,
                socksPort = s.socksPort + 30,
                httpPort = s.socksPort + 31,
                dnsServers = listOf(if (s.dnsProvider == "custom" && s.customDns.isNotBlank()) s.customDns else "1.1.1.1"),
                bypassLan = s.bypassLan,
                bypassIran = s.bypassIran,
                logDir = File(android.content.DesktopCtx.cache, "logs").absolutePath,
                relaySocksPort = relayPort,
            ),
        )
        com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), "config prepared (relay->urnet)")
        val controller = DesktopCoreController(object : com.kuva.vpn.core.engine.KuvaCoreCallback() {
            override fun onEmitStatus(p0: Long, p1: String?): Long {
                p1?.let { com.kuva.vpn.core.engine.CoreLogStore.append(android.content.Context(), it) }
                return 0
            }
        })
        val rc = controller.startLoop(cfg, -1)
        if (rc != 0L || !waitSocks(s.socksPort + 30, timeoutMs = 12_000)) {
            controller.stopLoop()
            urnet.stop()
            connectionRepo.setState(ConnectionState.Error("xray core failed to start - see log viewer"))
            notifier.notifyError("core failed")
            return
        }
        this.controller = controller
        if (s.desktopTun) {
            val ok = tunManager.start(android.content.Context(), profile)
            if (!ok) com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[tun] enable failed - proxy mode continues")
        }
        connectionRepo.setState(ConnectionState.Connected(profile.name, profile.id))
        notifier.notifyConnected(profile.name)
        exitJob?.cancel()
        exitJob = serviceScope.launch {
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(10_000)
                info = exitIpChecker.lookup(s.socksPort)
                tries++
            }
            if (info != null) connectionRepo.setExitIp(info)
        }
        statsCollector.start()
        startCounterProxy(s.socksPort, s.socksPort + 30, s.socksPort + 1, s.socksPort + 31)
    }

    private fun startCounterProxy(extSocks: Int, coreSocks: Int, extHttp: Int, coreHttp: Int) {
'@

if ($v.IndexOf($fnA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (startCounterProxy head)" }
$v = $v.Replace($fnA, $fnR)
Write-Host "OK edit 4: startUrnetsRelayVpn added"

# edit 5: stopCore also stops the urnet child process
$stopA = '    fun stopCore() {'
$stopR = @'
    fun stopCore() {
        // PATCH 073: the URnetwork core is a child process - kill it too
        runCatching { com.kuva.vpn.di.DesktopGraph.graph.urnet.stop() }
'@

if ($v.IndexOf($stopA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (stopCore head)" }
$v = $v.Replace($stopA, $stopR)
Write-Host "OK edit 5: stopCore kills the urnet child"
Write-Norm $svc $v

Write-Host ""
Write-Host "PATCH 073c applied."
Write-Host "backups: *.bak-073c-$stamp"
Write-Host "--- test ---"
Write-Host "  1) copy urnet\kuva-urnet-win.exe -> composeApp\src\jvmMain\resources\engines\urnet\"
Write-Host "  2) Settings: engine = URnetwork, .\gradlew.bat :composeApp:run"
Write-Host "  3) connect - console: [urnet] starting core ... [ur] listening ... Connected"
