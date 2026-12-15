# 073diag: DIAGNOSTIC ONLY - log EVERY [ur] ev line, not just stage ones.
# The manager silently consumes prov/total/stats events, so the log shows
# nothing and we cannot tell whether the core emits provider counts.
# This flips the log-if to always-log. Fully reversible (same line back).
$ErrorActionPreference = "Stop"
$m = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $m)) { throw "073diag: UrnetCoreManager.kt not found - run from project root" }
$lines = [System.IO.File]::ReadAllLines((Resolve-Path $m).Path)
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("CoreLogStore.append(context, ") -and $lines[$i].Contains("[ur] ")) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: the ev log line not found - send the manager's ev block" }
if ($lines[$idx].Contains("// 073diag: every ev logged")) {
    Write-Host "073diag: already applied - nothing to do"; exit 0
}
$lines[$idx] = $lines[$idx].Substring(0, $lines[$idx].IndexOf("if (")) +
    '// 073diag: every ev logged' + $lines[$idx].Substring($lines[$idx].IndexOf("CoreLogStore"))
[System.IO.File]::WriteAllLines((Resolve-Path $m).Path, $lines, (New-Object System.Text.UTF8Encoding($false)))
Write-Host "073diag: every [ur] ev line now goes to the log (was stage-only)"
Write-Host "073diag: rebuild, connect urnet, wait 60 s, then send:"
Write-Host '  Get-Content "$env:USERPROFILE\.kuva-vpn\cache\logs\xray.log" | Select-String "ur\] ev" | Select-Object -Last 40'
