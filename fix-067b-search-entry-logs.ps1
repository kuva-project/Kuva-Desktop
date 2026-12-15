# PATCH 067b - search diagnostics: entry log, failure log, build marker
# Symptom: after 067, a search produced NO [067] console lines at all.
# Only two things can cause that: (a) the running binary predates the
# patch (gradle served a stale build - has happened before), or (b)
# searchFreeConfigs never ran (UI guard / never invoked). This patch
# prints a marker at search START, a stack trace on total failure, and
# bumps the Main.kt build banner to 067b so a fresh binary is provable
# at a glance.
$ErrorActionPreference = "Stop"
$root = "D:\My Project\Kuva-Desktop"
$stamp = Get-Date -Format "yyyyMMdd-HHmmss"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

function Read-Norm([string]$full) {
  $t = [System.IO.File]::ReadAllText($full, [System.Text.Encoding]::UTF8)
  return $t -replace "`r`n", "`n"
}
function Write-Norm([string]$full, [string]$text) {
  [System.IO.File]::WriteAllText($full, $text, $utf8NoBom)
}

# ---------- edit 1+2: FreeConfigUseCase.kt ----------
$uc = Join-Path $root "composeApp\src\jvmMain\kotlin\com\kuva\vpn\domain\usecase\FreeConfigUseCase.kt"
if (-not (Test-Path $uc)) { throw "missing: $uc" }
Copy-Item $uc "$uc.bak-067b-$stamp"
$u = Read-Norm $uc

$entryA = @'
        if (_progress.value.running) return
        cancelRequested = false
'@

$entryR = @'
        if (_progress.value.running) return
        cancelRequested = false
        println("[KUVA-DESKTOP][067b] search START: sources=${enabled?.size ?: -1} (-1 = all catalog)")
'@

if ($u.IndexOf($entryA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (entry)" }
$u = $u.Replace($entryA, $entryR)
Write-Host "OK edit 1: search START log"

$catchA = @'
        } catch (e: Exception) {
            // total failure: repo untouched
            _progress.value = _progress.value.copy(
'@

$catchR = @'
        } catch (e: Exception) {
            // total failure: repo untouched
            println("[KUVA-DESKTOP][067b] search FAILED: ${e.message}")
            e.printStackTrace()
            _progress.value = _progress.value.copy(
'@

if ($u.IndexOf($catchA, [System.StringComparison]::Ordinal) -lt 0) { throw "ANCHOR NOT FOUND (catch)" }
$u = $u.Replace($catchA, $catchR)
Write-Host "OK edit 2: total-failure log + stack trace"

Write-Norm $uc $u

# ---------- edit 3: Main.kt build banner 052 -> 067b ----------
$main = Get-ChildItem (Join-Path $root "composeApp\src\jvmMain") -Recurse -Filter "Main.kt" |
    Select-Object -First 1 -ExpandProperty FullName
if (-not $main) { throw "Main.kt not found under jvmMain" }
Copy-Item $main "$main.bak-067b-$stamp"
$t = Read-Norm $main
$marker = '[KUVA-DESKTOP] build 052'
$idx = $t.IndexOf($marker, [System.StringComparison]::Ordinal)
if ($idx -lt 0) { throw "ANCHOR NOT FOUND (build banner 052)" }
$t = $t.Remove($idx, $marker.Length).Insert($idx, '[KUVA-DESKTOP] build 067b')
Write-Norm $main $t
Write-Host "OK edit 3: build banner -> 067b (fresh-binary proof)"

Write-Host ""
Write-Host "PATCH 067b applied."
Write-Host "backups: *.bak-067b-$stamp"
Write-Host "--- test ---"
Write-Host "  1) .\gradlew.bat :composeApp:run"
Write-Host "  2) first console line must read: build 067b"
Write-Host "  3) press search in the app; expect [067b] search START at minimum"
