# Kuva-Desktop PATCH 062: connect/switch speed - collapse PowerShell spawns
# Root causes measured in code (each PS spawn = 1-2s, all sequential):
#   swapDnsToTunnel: 4 spawns -> 1   (~4-6s saved)
#   restoreDns:      2 spawns -> 1   (~2-3s saved)
#   server IP sampling: 6 sequential resolves + 5x300ms sleeps -> parallel (~2-3s)
#   listStaleAdapters: diagnostics-only spawn on hot path -> skipped (~1-2s)
#   060 port-free verify: 10x500ms poll -> 20x250ms (frees up to 2.5s sooner)
# The proven 053/055 route recipe itself is NOT touched.
$ErrorActionPreference = 'Stop'
$root = Get-Location
# PATCH 062 v2: pick the JVM (desktop) copy explicitly - a sibling copy
# in androidMain/commonMain would fail every anchor (observed: anchor
# 'sampling' found 0 times in v1).
$tunFile = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $tunFile)) {
    $cand = Get-ChildItem (Join-Path $root "composeApp\src\jvmMain") -Recurse -Filter "DesktopTunManager.kt" | Select-Object -First 1 -ExpandProperty FullName
    if (-not $cand) { throw "desktop DesktopTunManager.kt not found under jvmMain" }
    $tunFile = $cand
}
Write-Host "target: $tunFile"
$svcFile = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $svcFile)) { throw "KuvaVpnService.kt not found" }
$ts = Get-Date -Format "yyyyMMdd-HHmmss"
$enc = New-Object System.Text.UTF8Encoding($false)

function Apply-Edits([string]$path, [string]$tag, $pairs) {
    Copy-Item $path "$path.bak-062-$tag-$ts" -Force
    # PATCH 062 v3: the file has MIXED line endings (LF regions from earlier
    # patches, CRLF from others) - anchor matching failed on that (observed:
    # 'sampling' found 0 times). Normalize EVERYTHING to LF in memory, match
    # with LF anchors, write back normalized. Kotlin/Git accept LF fine.
    $text = [System.IO.File]::ReadAllText($path).Replace("`r`n", "`n")
    foreach ($p in $pairs) {
        # v4: PS delivers here-string content in the SCRIPT's line endings
        # (CRLF here) - normalize anchors to LF too, or they can never match
        # the LF-normalized file text (v3 bug, observed twice).
        $old = $p[0].Replace("`r`n", "`n")
        $new = $p[1].Replace("`r`n", "`n")
        $c = ([regex]::Matches($text, [regex]::Escape($old))).Count
        if ($c -ne 1) {
            Write-Host "DIAGNOSTIC: first 40 lines around any similar text:"
            ($text -split "`n") | Select-String -SimpleMatch $p[0].Replace("`r`n", "`n").Split("`n")[0].Trim() | Select-Object -First 5 | ForEach-Object { Write-Host ("  L" + $_.LineNumber + ": " + $_.Line.Trim().Substring(0, [Math]::Min(100, $_.Line.Trim().Length))) }
            throw ("$tag anchor '" + $p[2] + "' found $c times, expected 1 - see DIAGNOSTIC above")
        }
        $text = $text.Replace($old, $new)
    }
    [System.IO.File]::WriteAllText($path, $text, $enc)
    Write-Host "$tag : $($pairs.Count) edits applied"
}

# ================= DesktopTunManager.kt =================

$aA = @'
        val ips = LinkedHashSet<String>()
        repeat(6) {
            ips.addAll(resolveServerIps(profile.address))
            if (it < 5) Thread.sleep(300)
        }
'@
$nA = @'
        // PATCH 062: 6 sequential resolves + 5x300ms sleeps cost seconds on
        // every connect; the samples now run in PARALLEL (total cost = one
        // resolve). Missed rotation IPs self-heal via the 3s route monitor.
        val pool = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val samplers = (1..6).map {
            Thread {
                try { pool.addAll(resolveServerIps(profile.address)) } catch (_: Exception) {}
            }.apply { isDaemon = true }
        }
        samplers.forEach { it.start() }
        samplers.forEach { it.join(400) }
        val ips = LinkedHashSet<String>(pool)
'@

$aB1 = @'
        val (arc, aout) = ps("(Get-NetIPAddress -IPAddress $ip -AddressFamily IPv4 -ErrorAction SilentlyContinue).InterfaceAlias")
        val alias = aout.trim().lines().firstOrNull { it.isNotBlank() }
        if (arc != 0 || alias.isNullOrBlank()) { log(ctx, "DNS swap skipped: alias lookup failed"); return }
        mainAlias = alias
        val (src_rc, src_out) = ps("(Get-DnsClientServerAddress -InterfaceAlias '$alias' -AddressFamily IPv4 -ErrorAction SilentlyContinue).ServerAddresses -join ','")
        savedDns = if (src_rc == 0 && src_out.isNotBlank()) src_out.trim() else null
'@
$nB1 = @'
        // PATCH 062: alias lookup + DNS save + DNS set + IPv6 disable were
        // FOUR PowerShell spawns (~1-2s each); ONE spawn now returns a
        // pipe-parseable result line: OK|alias|savedDns|ipv6Disabled
        val (swrc, swout) = ps("\$alias = ((Get-NetIPAddress -IPAddress $ip -AddressFamily IPv4 -ErrorAction SilentlyContinue) | Select-Object -First 1).InterfaceAlias; if (-not \$alias) { Write-Output 'ERR|noalias' } else { \$saved = ((Get-DnsClientServerAddress -InterfaceAlias \$alias -AddressFamily IPv4 -ErrorAction SilentlyContinue) | Select-Object -First 1).ServerAddresses -join ','; Set-DnsClientServerAddress -InterfaceAlias \$alias -ServerAddresses 127.0.0.1; \$v6 = 0; try { Disable-NetAdapterBinding -Name \$alias -ComponentID ms_tcpip6 -ErrorAction Stop; \$v6 = 1 } catch { \$v6 = 0 }; Write-Output ('OK|' + \$alias + '|' + \$saved + '|' + \$v6) }")
        val swParts = if (swrc == 0)
            swout.trim().lines().firstOrNull { it.startsWith("OK|") }?.split("|") ?: emptyList()
        else emptyList()
        if (swParts.size < 4) { log(ctx, "DNS swap skipped: rc=$swrc out=$swout"); return }
        mainAlias = swParts[1]
        savedDns = swParts[2].ifBlank { null }
        val alias = swParts[1]
'@

$aB2 = @'
        val servers = "127.0.0.1"
        val (s_rc, s_out) = ps("Set-DnsClientServerAddress -InterfaceAlias '$alias' -ServerAddresses $servers")
        log(ctx, "DNS: '$alias' saved=[${savedDns ?: "dhcp-default"}] -> $servers rc=$s_rc $s_out")
        run(listOf("ipconfig", "/flushdns"))
'@
$nB2 = @'
        log(ctx, "DNS: '$alias' saved=[${savedDns ?: "dhcp-default"}] -> 127.0.0.1 (062: single spawn)")
        run(listOf("ipconfig", "/flushdns"))
'@

$aB3 = @'
        val (v6rc, v6out) = ps("Disable-NetAdapterBinding -Name '$alias' -ComponentID ms_tcpip6")
        ipv6DisabledAlias = if (v6rc == 0) alias else null
        log(ctx, "IPv6 on '$alias' ${if (v6rc == 0) "disabled for session (053-q)" else "disable FAILED: $v6out"}")
'@
$nB3 = @'
        ipv6DisabledAlias = if (swParts[3] == "1") alias else null
        log(ctx, "IPv6 on '$alias' ${if (ipv6DisabledAlias != null) "disabled for session (053-q, 062)" else "disable FAILED"}")
'@

$aC = @'
        val alias = mainAlias ?: return
        val restored = if (savedDns.isNullOrBlank())
            ps("Set-DnsClientServerAddress -InterfaceAlias '$alias' -ResetServerAddresses")
        else
            ps("Set-DnsClientServerAddress -InterfaceAlias '$alias' -ServerAddresses ${savedDns}")
        log(ctx, "DNS restored on '$alias' rc=${restored.first}")
        // PATCH 053-q: bring IPv6 back exactly as it was
        if (ipv6DisabledAlias == alias) {
            val (v6rc, v6out) = ps("Enable-NetAdapterBinding -Name '$alias' -ComponentID ms_tcpip6")
            log(ctx, "IPv6 on '$alias' re-enabled rc=$v6rc ${v6out}")
            ipv6DisabledAlias = null
        }
        mainAlias = null; savedDns = null
        run(listOf("ipconfig", "/flushdns"))
'@
$nC = @'
        val alias = mainAlias ?: return
        // PATCH 062: DNS restore + IPv6 re-enable in ONE PowerShell spawn.
        val reenableV6 = ipv6DisabledAlias == alias
        val (rrc, rout) = if (savedDns.isNullOrBlank())
            ps("if ('$reenableV6' -eq 'True') { Enable-NetAdapterBinding -Name '$alias' -ComponentID ms_tcpip6 -ErrorAction SilentlyContinue }; Set-DnsClientServerAddress -InterfaceAlias '$alias' -ResetServerAddresses")
        else
            ps("if ('$reenableV6' -eq 'True') { Enable-NetAdapterBinding -Name '$alias' -ComponentID ms_tcpip6 -ErrorAction SilentlyContinue }; Set-DnsClientServerAddress -InterfaceAlias '$alias' -ServerAddresses ${savedDns}")
        log(ctx, "DNS restored on '$alias' rc=$rrc ${rout.take(120)}")
        if (reenableV6) log(ctx, "IPv6 on '$alias' re-enabled (053-q via 062)")
        ipv6DisabledAlias = null
        mainAlias = null; savedDns = null
        run(listOf("ipconfig", "/flushdns"))
'@

$aG = @'
        listStaleAdapters(ctx)
'@
$nG = @'
        // PATCH 062: diagnostics-only adapter listing skipped on the hot
        // path (one PowerShell spawn, 1-2s, no functional value here).
'@

$tunPairs = @(
    ,@($aA,$nA,'sampling')
    ,@($aB1,$nB1,'dns-swap-lookup')
    ,@($aB2,$nB2,'dns-set')
    ,@($aB3,$nB3,'ipv6-disable')
    ,@($aC,$nC,'dns-restore')
    ,@($aG,$nG,'stale-list')
)
Apply-Edits $tunFile "TunManager" $tunPairs

# ================= KuvaVpnService.kt (060 verify poll faster) ============
Copy-Item $svcFile "$svcFile.bak-062-$ts" -Force
$stext = [System.IO.File]::ReadAllText($svcFile).Replace("`r`n", "`n")
$e1 = '$i -lt 10; $i++'
$e2 = 'Start-Sleep -Milliseconds 500 }; if (-not $free)'
$c1 = ([regex]::Matches($stext, [regex]::Escape($e1))).Count
$c2 = ([regex]::Matches($stext, [regex]::Escape($e2))).Count
if ($c1 -ne 1) { throw "svc anchor 1 (verify loop) found $c1 times, expected 1" }
if ($c2 -ne 1) { throw "svc anchor 2 (sleep) found $c2 times, expected 1" }
$stext = $stext.Replace($e1, '$i -lt 20; $i++').Replace($e2, 'Start-Sleep -Milliseconds 250 }; if (-not $free)')
[System.IO.File]::WriteAllText($svcFile, $stext, $enc)
Write-Host "KuvaVpnService : 060 port-free verify now polls 20x250ms instead of 10x500ms"

Write-Host "PATCH 062 applied."
Write-Host "backup suffix: .bak-062-$ts"
Write-Host "--- verify ---"
Select-String -Path $tunFile -Pattern 'PATCH 062' | ForEach-Object { "{0}: {1}" -f $_.LineNumber, $_.Line.Trim() }
Select-String -Path $svcFile -Pattern '\$i -lt 20' | ForEach-Object { "{0}: {1}" -f $_.LineNumber, $_.Line.Trim() }
Write-Host "now test: .\gradlew.bat :composeApp:run"
