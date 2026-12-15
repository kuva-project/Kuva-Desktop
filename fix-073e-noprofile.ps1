# PATCH 073e - URnetwork connects without a profile
# User wiped all xray configs; the power button in urnet mode died with
# "no selected profile" BEFORE the engine dispatch could run. The UR engine
# needs no user config, so when engineMode == "urnet" and no profile is
# selected, build a placeholder Profile and let PATCH 073's dispatch route
# it to startUrnetsRelayVpn (which ignores its content). xray/swift keep
# the profile guard unchanged.

$ErrorActionPreference = "Stop"

$svcPath = "composeApp\src\jvmMain\kotlin\com\kuva\vpn\core\service\KuvaVpnService.kt"
if (-not (Test-Path $svcPath)) { throw "DIAGNOSTIC: $svcPath missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $svcPath)

if (($lines -join "`n") -like '*PATCH 073e*') {
    Write-Host "073e: already patched - skipping"
    return
}

$placeholder = @'
Profile(scope = Profile.Scope.PERSONAL, name = "URnetwork",
                                protocol = Profile.Protocol.SOCKS, address = "127.0.0.1", port = 9)
'@
# normalize: single expression line pair (indent fixed per site below)
$expr1 = 'Profile(scope = Profile.Scope.PERSONAL, name = "URnetwork", protocol = Profile.Protocol.SOCKS, address = "127.0.0.1", port = 9)'

# ---------- site A: initial start ----------
$idxA = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -match 'val profile = g\.profileRepository\.getSelected\(\) \?: run \{') { $idxA = $i; break }
}
if ($idxA -lt 0) { throw "DIAGNOSTIC: site A anchor (val profile ?: run) not found" }
# find the run block's closing brace: first line after idxA that trims to '}'
$endA = -1
for ($j = $idxA + 1; $j -lt $lines.Count; $j++) {
    if ($lines[$j].Trim() -eq '}') { $endA = $j; break }
}
if ($endA -lt 0) { throw "DIAGNOSTIC: site A closing brace not found" }
$indA = [regex]::Match($lines[$idxA], '^(\s*)').Groups[1].Value

$newA = @(
    "$indA// PATCH 073e: URnetwork needs no user config - a placeholder profile",
    "$indA// drives the engine dispatch (startUrnetsRelayVpn ignores its content).",
    "$indA// xray/swift keep the no-profile guard unchanged.",
    "$indA" + 'val profile = g.profileRepository.getSelected() ?: if (',
    "$indA" + '    g.settingsRepository.current.engineMode == "urnet"',
    "$indA) {",
    "$indA    $expr1",
    "$indA} else {",
    "$indA" + '    g.connectionRepository.setState(ConnectionState.Error("no selected profile"))',
    "$indA    return@runBlocking",
    "$indA}"
)
$lines.RemoveRange($idxA, $endA - $idxA + 1)
$lines.InsertRange($idxA, [System.Collections.Generic.List[string]]$newA)
Write-Host "073e: site A (initial start) patched"

# ---------- site B: pendingStart re-run loop ----------
$idxB = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i] -match 'val p2 = g\.profileRepository\.getSelected\(\) \?: return@runBlocking') { $idxB = $i; break }
}
if ($idxB -lt 0) { throw "DIAGNOSTIC: site B anchor (p2 ?: return) not found" }
$indB = [regex]::Match($lines[$idxB], '^(\s*)').Groups[1].Value
$newB = @(
    "$indB// PATCH 073e: same placeholder rule for a queued switch",
    "$indB" + 'val p2 = g.profileRepository.getSelected() ?: if (g.settingsRepository.current.engineMode == "urnet") ' + $expr1 + ' else return@runBlocking'
)
$lines.RemoveAt($idxB)
$lines.InsertRange($idxB, [System.Collections.Generic.List[string]]$newB)
Write-Host "073e: site B (pending switch) patched"

Set-Content -Path $svcPath -Value $lines -Encoding UTF8
Write-Host "073e: done - next: restart the app, pick URnetwork, connect with zero configs"
