# 073z12f: END of the z12 diag saga. The injected catch text reached the
# child PowerShell MANGLED (runtime "The term 'ry' is not recognized"),
# and BEFORE any z12 meddling the same spawn logged "disabled for session"
# successfully. So: restore the PRISTINE 062 spawn line (full-line replace,
# identified by 'Set-DnsClientServerAddress' - no fragile inner anchors)
# and revert the FAILED log line. No diagnostics left in the file.
$ErrorActionPreference = "Stop"
$f = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\tunnel\DesktopTunManager.kt"
if (-not (Test-Path $f)) { throw "073z12f: file not found" }
$lines = [System.IO.File]::ReadAllLines((Resolve-Path $f).Path)

$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains('Set-DnsClientServerAddress')) { $idx = $i; break }
}
if ($idx -lt 0) { throw "073z12f: spawn line not found" }

# PS single-quoted literal: inner single quotes are doubled, backslashes
# are literal. Kotlin will see \$ escapes and interpolate $ip itself.
$pristine = '        val (swrc, swout) = ps("\$alias = ((Get-NetIPAddress -IPAddress $ip -AddressFamily IPv4 -ErrorAction SilentlyContinue) | Select-Object -First 1).InterfaceAlias; if (-not \$alias) { Write-Output ''ERR|noalias'' } else { \$saved = ((Get-DnsClientServerAddress -InterfaceAlias \$alias -AddressFamily IPv4 -ErrorAction SilentlyContinue) | Select-Object -First 1).ServerAddresses -join '',''; Set-DnsClientServerAddress -InterfaceAlias \$alias -ServerAddresses 127.0.0.1; \$v6 = 0; try { Disable-NetAdapterBinding -Name \$alias -ComponentID ms_tcpip6 -ErrorAction Stop; \$v6 = 1 } catch { \$v6 = 0 }; Write-Output (''OK|'' + \$alias + ''|'' + \$saved + ''|'' + \$v6) }")'
$lines[$idx] = $pristine

# revert the FAILED log line to its original form
for ($i = 0; $i -lt $lines.Count; $i++) {
    $lines[$i] = $lines[$i].Replace('else "disable FAILED [" + swout.take(200).trim() + "]"}', 'else "disable FAILED"}')
}

[System.IO.File]::WriteAllText((Resolve-Path $f).Path, ($lines -join "`r`n") + "`r`n", (New-Object System.Text.UTF8Encoding($false)))

$check = [System.IO.File]::ReadAllText((Resolve-Path $f).Path)
if ($check.Contains('073z12') -or $check.Contains('V6ERR')) {
    throw "073z12f: diag remnants still present - send me the output of: Select-String -Path '$f' -Pattern 'Set-DnsClientServerAddress'"
}
Write-Host "073z12f: pristine 062 spawn restored, all z12 diag removed"
Write-Host "073z12f: rebuild - .\gradlew.bat :composeApp:run"
Write-Host '073z12f: connect, then: Get-Content "$env:USERPROFILE\.kuva-vpn\cache\logs\xray.log" | Select-String "IPv6 on" | Select-Object -Last 2'
