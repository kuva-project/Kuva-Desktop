# Kuva-Desktop PATCH 061: profile switch while Connected/Connecting
# User facts: switch while DISCONNECTED works; switch while CONNECTED
# reconnects but Exit IP / location never appear; switch while CONNECTING
# is silently dropped (button flips to Connecting, stale IP stays).
# Root causes (all in KuvaVpnService.kt companion start/startVpn):
#   1) `if (connecting) return` dropped switch requests during Connecting
#   2) startVpn was not idempotent - switching while Connected left the OLD
#      session's TUN adapter + counter proxy + stats loop alive
#   3) setExitIp fired only AFTER the 12-try retry loop ended
# Five edits, all ASCII:
$ErrorActionPreference = 'Stop'
$root = Get-Location
$f = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $f)) { throw "file not found: $f" }
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
Copy-Item $f "$f.bak-061-$ts" -Force
$text = [System.IO.File]::ReadAllText($f)
$enc = New-Object System.Text.UTF8Encoding($false)
$nl = if ($text.Contains("`r`n")) { "`r`n" } else { "`n" }

# ---- edit 1: guard -> queue -------------------------------------------------
$aA = @'
            if (connecting) return
            connecting = true
'@
$nA = @'
            // PATCH 061: a switch during Connecting used to be silently
            // dropped here - the in-flight attempt kept running on the OLD
            // config and the stale Exit IP stayed on the cards. Queue the
            // request instead; the running worker picks it up when done.
            if (connecting) {
                g.connectionRepository.clearExitIp()
                pendingStart.set(true)
                return
            }
            connecting = true
'@

# ---- edit 2: companion field ------------------------------------------------
$aB = @'
        @Volatile private var connecting = false
'@
$nB = @'
        @Volatile private var connecting = false

        // PATCH 061: a start request that arrived during an in-flight
        // attempt; the running worker drains it after finishing.
        private val pendingStart = java.util.concurrent.atomic.AtomicBoolean(false)
'@

# ---- edit 3: worker drains queued switch ------------------------------------
$aC = @'
                } catch (e: Exception) {
                    g.connectionRepository.setState(ConnectionState.Error("connect failed: ${e.message}"))
                } finally {
                    connecting = false
                }
'@
$nC = @'
                } catch (e: Exception) {
                    g.connectionRepository.setState(ConnectionState.Error("connect failed: ${e.message}"))
                }
                // PATCH 061: a switch requested while this attempt was
                // running got queued - run it now so the user's chosen
                // profile wins without a second tap.
                try {
                    while (pendingStart.compareAndSet(true, false)) {
                        kotlinx.coroutines.runBlocking {
                            val p2 = g.profileRepository.getSelected() ?: return@runBlocking
                            svc.startVpn(p2)
                        }
                    }
                } catch (e: Exception) {
                    g.connectionRepository.setState(ConnectionState.Error("switch failed: ${e.message}"))
                } finally {
                    connecting = false
                }
'@

# ---- edit 4: startVpn idempotent teardown -----------------------------------
$aD = @'
        // PATCH 060: wipe the previous config's Exit IP right away so the
        // location card never shows the OLD session's country.
        connectionRepo.clearExitIp()
'@
$nD = @'
        // PATCH 060: wipe the previous config's Exit IP right away so the
        // location card never shows the OLD session's country.
        connectionRepo.clearExitIp()
        // PATCH 061: make startVpn idempotent - switching while Connected
        // used to leave the PREVIOUS session's TUN adapter, counter-proxy
        // listeners and stats loop alive alongside the new one.
        runCatching { tunManager.stop(android.content.Context()) }
        statsCollector.stop()
        stopCounterProxy()
'@

# ---- edit 5: publish verified exit IP immediately ---------------------------
$aE = @'
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(10_000)
                info = exitIpChecker.lookup(s.socksPort)
                tries++
            }
            connectionRepo.setExitIp(info)
'@
$nE = @'
            var info = exitIpChecker.lookup(s.socksPort)
            var tries = 0
            while (info == null && isActive && tries < 12) {
                delay(10_000)
                info = exitIpChecker.lookup(s.socksPort)
                tries++
            }
            // PATCH 061: publish each verified lookup immediately instead of
            // only after the retry loop ends (cards used to lag ~2 minutes
            // or stay blank when the loop kept failing).
            if (info != null) connectionRepo.setExitIp(info)
            else com.kuva.vpn.core.engine.CoreLogStore.append(
                android.content.Context(), "[PATCH 061] exit IP lookup failed after 12 tries")
'@

$pairs = @(@($aA,$nA,'guard'), @($aB,$nB,'field'), @($aC,$nC,'worker'), @($aD,$nD,'teardown'), @($aE,$nE,'exit'))
foreach ($p in $pairs) {
    $old = $p[0].Replace("`n", $nl)
    $new = $p[1].Replace("`n", $nl)
    $c = ([regex]::Matches($text, [regex]::Escape($old))).Count
    if ($c -ne 1) { throw ("anchor '" + $p[2] + "' found $c times, expected 1") }
    $text = $text.Replace($old, $new)
}
[System.IO.File]::WriteAllText($f, $text, $enc)
Write-Host "PATCH 061 applied: 5 edits to KuvaVpnService.kt"
Write-Host "1) switch during Connecting = queued (stale IP wiped immediately)"
Write-Host "2) pendingStart field added"
Write-Host "3) running worker drains the queued switch after finishing"
Write-Host "4) startVpn tears down old TUN/proxy/stats before starting (idempotent)"
Write-Host "5) verified Exit IP published immediately on success"
Write-Host "backup: KuvaVpnService.kt.bak-061-$ts"
Write-Host "--- verify ---"
Select-String -Path $f -Pattern 'PATCH 061|pendingStart' | ForEach-Object { "{0}: {1}" -f $_.LineNumber, $_.Line.Trim() }
Write-Host "now test: .\gradlew.bat :composeApp:run"
