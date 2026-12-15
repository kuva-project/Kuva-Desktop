# PATCH 073q - spawn visibility: log the exact args the manager passes and
# the core's stage events. Manual FR run worked (curl=FR on 10850) while the
# app spawn with the same JSON stays US - the difference must show up either
# in the args line or in the core's {"location":...} stage event, which the
# manager received all along but never logged.

$ErrorActionPreference = "Stop"

$m = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\engine\UrnetCoreManager.kt"
if (-not (Test-Path $m)) { throw "DIAGNOSTIC: $m missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $m)

if (($lines -join "`n").Contains('PATCH 073q')) {
    Write-Host "073q: already applied - skipping"
    return
}

# ---- edit 1: log the full args list right after the -location wiring ----
$idx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains('listOf("-location"')) { $idx = $i; break }
}
if ($idx -lt 0) { throw "DIAGNOSTIC: -location args line not found" }
$indent = [regex]::Match($lines[$idx], '^(\s*)').Groups[1].Value
$argsLog = @(
    "$indent// PATCH 073q: prove what the child receives - compare with the",
    "$indent// working manual spawn; the stage ev below shows how it applied.",
    "$indent" + 'CoreLogStore.append(context, "[urnet] args: " + args.joinToString(" "))'
)
$lines.InsertRange($idx + 1, [System.Collections.Generic.List[string]]$argsLog)

# ---- edit 2: log stage events (the {"location":...} line) ----
$idx2 = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains('startsWith("ev ")')) { $idx2 = $i; break }
}
if ($idx2 -lt 0) { throw "DIAGNOSTIC: ev branch not found" }
$indent2 = [regex]::Match($lines[$idx2], '^(\s*)').Groups[1].Value
$evLog = @(
    "$indent2" + '// PATCH 073q: the connect stage carries the applied location -',
    "$indent2" + '// "best":true here means the core fell back despite the pin.',
    "$indent2" + 'if (body.contains(""stage"")) CoreLogStore.append(context, "[ur] " + body)'
)
$lines.InsertRange($idx2 + 1, [System.Collections.Generic.List[string]]$evLog)

Set-Content -Path $m -Value $lines -Encoding UTF8
Write-Host "073q: spawn args + stage events now logged"
