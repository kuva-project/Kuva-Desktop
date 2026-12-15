# PATCH 073t2 - full strict.go rewrite (repairs the 073t line-surgery bug:
# the inner "if" closer matched as the method end, orphaning the second half
# of FindProviders2 -> syntax error at strict.go:109). This script overwrites
# the WHOLE file with the complete, logging-enabled version - idempotent.

$ErrorActionPreference = "Stop"

$strictGo = @'
package main

// PATCH 073r/073t: strict location discovery with file diagnostics.
//
// ConnectLocation is a preference: with Strict unset the platform answers a
// location request from its region, then its country (connect
// FindProviders2Args.Strict), so a pinned FR/DE/TR session silently rides
// US/CA providers when the pinned pool is unavailable from the user's
// network. Strict=true asks for the requested locations only.
//
// Injected through DeviceLocalSettings.ProviderDiscovery (Go-only field),
// which device_local.go passes through destinationProviderDiscovery to the
// api multi client generator (our location carries no ExcludeLocationIds,
// so the wrapper passes through unwrapped).
//
// 073t: every call appends to %USERPROFILE%\.kuva-vpn\cache\logs\
// strict-discovery.log, independent of the app's [ur] parser.

import (
	"context"
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"time"

	connect "github.com/urnetwork/connect/v2026"
	"github.com/urnetwork/sdk/v2026"
)

type strictDiscovery struct {
	api *sdk.Api
}

func newStrictDiscovery(space *sdk.NetworkSpace) *strictDiscovery {
	return &strictDiscovery{api: space.GetApi()}
}

// Implements connect.NetworkProviderDiscovery.
func (d *strictDiscovery) FindProviders2(
	ctx context.Context,
	byJwt string,
	args *connect.FindProviders2Args,
) (*connect.FindProviders2Result, error) {
	args.Strict = true
	d.logf("call specs=%d strict=true", len(args.Specs))
	sdkArgs := &sdk.FindProviders2Args{}
	b, merr := json.Marshal(args)
	if merr != nil {
		d.logf("marshal args error: %v", merr)
	} else {
		d.logf("sent %s", wireHead(b, 240))
		if uerr := json.Unmarshal(b, sdkArgs); uerr != nil {
			d.logf("UNMARSHAL FAIL (bridge): %v", uerr)
		}
	}
	d.api.SetByJwt(byJwt)
	res, err := d.api.FindProviders2SyncWithContext(ctx, sdkArgs)
	if err != nil {
		d.logf("err=%v", err)
		return nil, err
	}
	out := &connect.FindProviders2Result{}
	if res != nil {
		if rb, jerr := json.Marshal(res); jerr == nil {
			if uerr := json.Unmarshal(rb, out); uerr != nil {
				d.logf("answer bridge error: %v", uerr)
			}
		}
	}
	sample := []string{}
	for i, pr := range out.Providers {
		if 5 <= i {
			break
		}
		cc := ""
		if pr.Location != nil {
			cc = pr.Location.CountryCode
		}
		sample = append(sample, cc+"/"+pr.Match)
	}
	d.logf("result providers=%d sample=%s", len(out.Providers), strings.Join(sample, ","))
	return out, nil
}

// append-only diagnostics file, independent of the app's [ur] parser
func (d *strictDiscovery) logf(format string, a ...any) {
	home, herr := os.UserHomeDir()
	if herr != nil {
		return
	}
	path := filepath.Join(home, ".kuva-vpn", "cache", "logs", "strict-discovery.log")
	f, oerr := os.OpenFile(path, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0644)
	if oerr != nil {
		return
	}
	defer f.Close()
	fmt.Fprintf(f, "%s [strict] %s\n", time.Now().Format("15:04:05.000"), fmt.Sprintf(format, a...))
}

func wireHead(b []byte, n int) string {
	if n < len(b) {
		b = b[:n]
	}
	return string(b)
}
'@

Set-Content -Path "urnet\strict.go" -Value $strictGo -Encoding UTF8
Write-Host "073t2: strict.go fully rewritten (logging version, syntax repaired)"
