# KUVA-Desktop — Project Handoff Notes

## What this is
Kotlin Multiplatform single-module (`composeApp`) desktop app: the Android KUVAVpn UI
running on Windows via Compose for Desktop (JVM target only, `jvm()`).
Source of truth: `composeApp/src/jvmMain/kotlin/`.

## How it runs
- Kotlin 2.0.21, Compose Multiplatform 1.7.3, Gradle 8.11.1, JDK 21 (Temurin).
- Run: `.\gradlew.bat :composeApp:run` from project root on Windows.
- Build: same task with `--package` or the standard desktop distributions.

## Architecture
- Android classes (`android.*`, `androidx.*`, `libv2ray.*`, `javax.inject`) are
  provided by hand-written desktop shims under `composeApp/src/jvmMain/kotlin/`
  (`android/`, `androidx/`, `dagger/`, `javax/`, `libv2ray/` folders).
- Manual DI: `com/kuva/vpn/di/DesktopGraph.kt` (replaces Hilt).
- Strings: `KuvaStrings` (EN + FA). Icons: `KuvaDrawables` (reflection-loaded
  drawables, `stream()` with file fallback).
- Xray core binary: `engines/xray/xray.exe` (Xray 26.11.9, windows/amd64), launched
  as a subprocess. Live ports: SOCKS 10808 / HTTP 10809; test ports 10812+.

## Confirmed working (user-tested)
- App launches, connects through real xray.exe subprocess; traffic flows via SOCKS.
- Config parsing (ss/vmess/vless/trojan share links + raw JSON), subscription fetch,
  config list, selection, time/traffic cards (Time card verified).
- Ping (build 049 logic): single plain-HTTP probe on port 80 THROUGH the tunnel
  SOCKS (10812+), timer from before connect; TLS-first and two-round variants exist
  in code behind the `tls` parameter but are NOT active.
- Taskbar icon: transparent shield tile (`ic_taskbar_*.png`, shield fills tile).
- Free-config search works only while the app is connected: fetches ride the tunnel
  (build 052 added SOCKS 127.0.0.1:10808 client to ConfigDiscoveryEngine with
  direct fallback). Verified in sandbox: engine found 50 configs from a live source.

## Known issues / open items (user's remaining list)
1. Exit IP card shows a frozen Sweden IP — ExitIpChecker exists and was routed
   through NO_PROXY once, needs re-verification on the user's machine.
2. Download/Upload cards show 0 — counter proxy (socksPort+30/+31) implemented,
   not yet confirmed working on user machine.
3. Wrong protocol label on some raw-JSON configs (parseRawJson fix applied,
   unverified).
4. Manually added configs not merging into the subscription list flow
   (survivor-skip logic exists, unverified).
5. MSI packaging and tray icon: not started.
6. TUN / system-wide routing: explicitly OUT OF SCOPE for this assistant — user was
   told to study sing-box/sing-tun or v2rayN instead. Whoever continues this project
   should know the user wants system-wide traffic through the core eventually.

## Version banner
`Main.kt` prints `[KUVA-DESKTOP] build NNN — ...` at startup. Current: build 052.
The user verifies every patch landed by reading this banner — always bump it.

## Working conventions used with the previous assistant
- Patches delivered as zips with paths relative to project root (extract at root).
- After each patch: compile-check, bump banner, deliver partial zip unless big.
- User prefers one issue at a time, plain Persian replies, English code/comments.
