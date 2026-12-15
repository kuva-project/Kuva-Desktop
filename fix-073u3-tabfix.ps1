# PATCH 073u3 - repairs 073u2: PowerShell does not treat "\t" in
# double-quoted strings as a tab (its escape is the backtick), so the log
# lines inserted into run.go carry LITERAL backslash-t characters and the Go
# compiler rejects them (run.go:116 invalid character U+005C).
# Fix: in run.go, for every line that STARTS with literal backslash-t runs,
# replace each literal \t with a real tab. Idempotent; touches nothing else.

$ErrorActionPreference = "Stop"

$r = "urnet\run.go"
if (-not (Test-Path $r)) { throw "DIAGNOSTIC: $r missing" }
$lines = [System.Collections.Generic.List[string]](Get-Content $r)

$fixed = 0
for ($i = 0; $i -lt $lines.Count; $i++) {
    $l = $lines[$i]
    if ($l.StartsWith("\t")) {
        # count leading literal \t groups, replace with real tabs
        $n = 0
        while ($l.Substring($n * 2).StartsWith("\t")) { $n++ }
        $rest = $l.Substring($n * 2)
        $tabs = ""
        for ($j = 0; $j -lt $n; $j++) { $tabs += "`t" }
        $lines[$i] = $tabs + $rest
        $fixed++
    }
}

Set-Content -Path $r -Value $lines -Encoding UTF8
Write-Host "073u3: repaired $fixed literal-`\t lines in run.go"

# safety scan: no literal backslash-t may remain anywhere at a line start
$bad = 0
foreach ($l in (Get-Content $r)) { if ($l.StartsWith("\t")) { $bad++ } }
if (0 -lt $bad) { throw "DIAGNOSTIC: $bad literal-\t lines still present" }
Write-Host "073u3: run.go clean - rebuild now"
