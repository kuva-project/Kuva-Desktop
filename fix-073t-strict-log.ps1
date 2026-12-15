# PATCH 073t - strict discovery diagnostics: every FindProviders2 call through
# the strict wrapper now appends one block to
# %USERPROFILE%\.kuva-vpn\cache\logs\strict-discovery.log, independent of the
# app's [ur] parser:
#   [strict] call specs=<n> strict=true
#   [strict] sent <head of outgoing args JSON>   (proves Strict rode the wire)
#   [strict] err=<err>                            (or)
#   [strict] result providers=<n> sample=CC/match,... head=<head of answer>
# Verdicts:
#   no "call" lines while a pinned session runs -> wrapper never invoked
#     (injection path broken -> next: generatorFunc / settings copy)
#   call with providers>0 all FR/match empty -> Strict WORKS; churn was the
#     unpinned fallback and exit should now stay FR
#   call with providers=0 or err -> server genuinely holds no FR pool right
#     now; the wait we designed for is correct behavior

$ErrorActionPreference = "Stop"

$p = "urnet\strict.go"
if (-not (Test-Path $p)) { throw "DIAGNOSTIC: $p missing - run fix-073r first" }

$lines = [System.Collections.Generic.List[string]](Get-Content $p)
if (($lines -join "`n").Contains("strict-discovery.log")) {
    Write-Host "073t: already applied - skipping"
    return
}

# replace the whole FindProviders2 method body with the logging version
$start = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Contains("func (d *strictDiscovery) FindProviders2(")) { $start = $i; break }
}
if ($start -lt 0) { throw "DIAGNOSTIC: FindProviders2 method not found in strict.go" }

# find the closing brace of the method: the first line that is exactly "}"
$end = -1
for ($i = $start + 1; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Trim() -eq "}") { $end = $i; break }
}
if ($end -lt 0) { throw "DIAGNOSTIC: closing brace not found" }

$method = @'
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
		d.logf("sent %s", head(b, 240))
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

func head(b []byte, n int) string {
	if n < len(b) {
		b = b[:n]
	}
	return string(b)
}
'@

$newLines = [System.Collections.Generic.List[string]]$method
$lines.RemoveRange($start, $end - $start + 1)
$lines.InsertRange($start, $newLines)

# extend the imports
$impIdx = -1
for ($i = 0; $i -lt $lines.Count; $i++) {
    if ($lines[$i].Trim() -eq '"encoding/json"') { $impIdx = $i; break }
}
if ($impIdx -lt 0) { throw "DIAGNOSTIC: import anchor not found" }
$imports = [System.Collections.Generic.List[string]]@(
    '"fmt"',
    '"os"',
    '"path/filepath"',
    '"strings"',
    '"time"'
)
$lines.InsertRange($impIdx + 1, $imports)

Set-Content -Path $p -Value $lines -Encoding UTF8
Write-Host "073t: strict.go now logs every discovery call to ~\.kuva-vpn\cache\logs\strict-discovery.log"
