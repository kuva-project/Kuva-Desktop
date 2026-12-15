# PATCH 073r - strict location discovery: the REAL fix for silent fallback
# Found in the SDK source: connect FindProviders2Args.Strict asks for the
# requested locations ONLY. Unset (the SDK never sets it), the platform
# answers a city/region/location request from its region, then its country -
# exactly the US->CA->DE churn we measured. DeviceLocalSettings has a
# Go-only field ProviderDiscovery (json:"-") that device_local.go passes
# through destinationProviderDiscovery into the api multi client generator,
# so our own core can inject a strict wrapper. Strict means: pinned
# providers or WAIT - never silent best-available.

$ErrorActionPreference = "Stop"

# ---- file 1: urnet/strict.go ----
$strictGo = @'
package main

// PATCH 073r: strict location discovery.
//
// ConnectLocation is a preference: with Strict unset the platform answers a
// location request from its region, then its country (connect
// FindProviders2Args.Strict), so a pinned FR/DE/TR session silently rides
// US/CA providers when the pinned pool is unavailable from the user's
// network. Strict=true asks for the requested locations only: the window
// then either finds pinned providers or keeps searching - no silent
// best-available fallback.
//
// Injected through DeviceLocalSettings.ProviderDiscovery (Go-only field),
// which device_local.go passes through destinationProviderDiscovery to the
// api multi client generator (our location carries no ExcludeLocationIds,
// so the wrapper passes through unwrapped).

import (
	"context"
	"encoding/json"

	connect "github.com/urnetwork/connect/v2026"
	"github.com/urnetwork/sdk/v2026"
)

type strictDiscovery struct {
	api *sdk.Api
}

func newStrictDiscovery(space *sdk.NetworkSpace) *strictDiscovery {
	return &strictDiscovery{api: space.GetApi()}
}

// Implements connect.NetworkProviderDiscovery. The request goes out with
// Strict set; the call is bridged through the space's Api (its client
// strategy and auth) and the answer converted back to the connect type.
func (d *strictDiscovery) FindProviders2(
	ctx context.Context,
	byJwt string,
	args *connect.FindProviders2Args,
) (*connect.FindProviders2Result, error) {
	args.Strict = true
	sdkArgs := &sdk.FindProviders2Args{}
	if b, err := json.Marshal(args); err == nil {
		_ = json.Unmarshal(b, sdkArgs)
	}
	d.api.SetByJwt(byJwt)
	res, err := d.api.FindProviders2SyncWithContext(ctx, sdkArgs)
	if err != nil {
		return nil, err
	}
	out := &connect.FindProviders2Result{}
	if res != nil {
		if b, jerr := json.Marshal(res); jerr == nil {
			_ = json.Unmarshal(b, out)
		}
	}
	return out, nil
}
'@

$strictPath = "urnet\strict.go"
$needWrite = $true
if (Test-Path $strictPath) {
    if ((Get-Content $strictPath -Raw).Contains("PATCH 073r")) { $needWrite = $false }
}
if ($needWrite) {
    [System.IO.File]::WriteAllText((Join-Path (Get-Location) $strictPath), $strictGo)
    Write-Host "073r: wrote urnet/strict.go"
} else {
    Write-Host "073r: strict.go already present"
}

# ---- file 2: run.go wiring ----
$r = "urnet\run.go"
if (-not (Test-Path $r)) { throw "DIAGNOSTIC: $r missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $r)
if (($lines -join "`n").Contains('PATCH 073r')) {
    Write-Host "073r: run.go already patched"
    return
}

$a1 = 'settings.DefaultBlockerEnabled = o.blocker'
$i1 = -1
for ($i = 0; $i -lt $lines.Count; $i++) { if ($lines[$i].Trim() -eq $a1) { $i1 = $i; break } }
if ($i1 -lt 0) { throw "DIAGNOSTIC: settings blocker line not found" }
$indent = [regex]::Match($lines[$i1], '^(\s*)').Groups[1].Value
$insert = @(
"$indent// PATCH 073r: strict discovery for a country pin - without Strict the",
"$indent// platform answers a location request from its region, then its country,",
"$indent// so a pinned FR/DE silently rides US/CA (FindProviders2Args.Strict in",
"$indent// the connect source; the SDK never sets it). With Strict the window",
"$indent// only ever sees the pinned location's providers and WAITS when none",
"$indent// answer - no silent best-available fallback.",
"$indent" + 'loc := parseLocation(o.location)',
"$indent" + 'if loc.ConnectLocationId != nil && !loc.ConnectLocationId.BestAvailable {',
"$indent" + '    settings.ProviderDiscovery = newStrictDiscovery(space)',
"$indent" + '    line("strict location pin")',
"$indent}"
)
$lines.InsertRange($i1 + 1, [System.Collections.Generic.List[string]]$insert)

$a2 = 'device.SetConnectLocation(parseLocation(o.location))'
$i2 = -1
for ($i = 0; $i -lt $lines.Count; $i++) { if ($lines[$i].Trim() -eq $a2) { $i2 = $i; break } }
if ($i2 -lt 0) { throw "DIAGNOSTIC: SetConnectLocation line not found" }
$lines[$i2] = $lines[$i2].Replace('parseLocation(o.location)', 'loc')

Set-Content -Path $r -Value $lines -Encoding UTF8
Write-Host "073r: run.go wired (strict discovery + single parseLocation)"
