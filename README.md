# KUVA VPN — Desktop

**English | [فارسی](README.fa.md)**

[![Version](https://img.shields.io/badge/version-1.4.1-blue)]()
[![Platform](https://img.shields.io/badge/platform-Windows%2010%2F11-lightgrey)]()
[![License](https://img.shields.io/badge/license-GPL--3.0-green)](LICENSE)

KUVA VPN is an open-source, multi-engine VPN client for Windows, built with Kotlin
Multiplatform and Compose for Desktop. It bundles three independent tunnel engines
and routes all system traffic through a TUN adapter.

> This is the desktop port of the KUVAVpn Android app — same UI, same ViewModels,
> same settings, running on the Windows JVM.

## Features

- **Three engines, one client**
  - **Xray** — full Xray-core subprocess: VLESS / VMess / Trojan / Shadowsocks,
    subscriptions, raw JSON configs, custom routing rules
  - **URnetwork** — Go-based provider network (URnet) with exit-country selection
  - **KUVA Swift** — aether core: WARP-family MASQUE, WireGuard, GOOL (guaranteed
    non-IR exit), optional Psiphon chain / reverse carrier mode
- **System-wide TUN tunnel** (wintun) — every app is covered, no per-app proxy setup
- **Iran bypass** — Iranian-IP traffic (banks, gov, local CDNs) goes direct;
  everything else rides the tunnel
- **QUIC block** — udp/443 is blocked on the tunnel so browsers fall back to
  HTTP/2 instantly instead of stalling
- **Live connection progress** — per-engine staged progress bar
- **System tray** — full tray menu with country flags, quick connect/disconnect
- **Fast boot** — app is usable in under 4 seconds
- **Persian + English UI**, free-config search, and more

## Download

Grab the latest installer (`KUVA VPN-1.4.1.msi`) from the
[Releases](https://github.com/kuva-project/Kuva-Desktop/releases) page.

The MSI bundles every engine binary — no separate downloads needed.

## Build from source

Requirements: **Windows 10/11**, **JDK 21** (Temurin recommended).

```powershell
# run from source
.\gradlew.bat :composeApp:run

# build the MSI installer
.\gradlew.bat :composeApp:packageDistributionForCurrentOS
# output: composeApp\build\compose\binaries\main\msi\
```

The engine binaries (Xray, aether, URnet core, tun2socks, wintun) are already
tracked under `composeApp/src/jvmMain/resources/engines/` and are self-extracted
to `%USERPROFILE%\.kuva-vpn\engines\` at first launch.

## Project layout

```
composeApp/src/jvmMain/kotlin/com/kuva/vpn/          app source (ported from Android)
composeApp/src/jvmMain/kotlin/android|androidx|...   hand-written desktop shims
composeApp/src/jvmMain/resources/engines/            bundled engine binaries
docs/PROJECT-HANDOFF.md                              architecture + open issues
```

Kotlin 2.0.21 · Compose Multiplatform 1.7.3 · Gradle 8.11.1 · JDK 21.

Manual DI lives in `com/kuva/vpn/di/DesktopGraph.kt` (replaces Hilt on desktop).

## Credits & third-party components

- [Xray-core](https://github.com/XTLS/Xray-core) — XTLS team
- [Aether](https://github.com/nicepkg/aether) v2.5.0 (KUVA Swift core) — AGPL-3.0, with lyrebird & psiphon-tunnel-core
- [URnetwork](https://github.com/bringyour) SDK
- [tun2socks](https://github.com/eycorsican/go-tun2socks) · [wintun](https://www.wintun.net/)

Full license texts ship with the app (see `LICENSES/` next to each engine after
self-extraction) and in `composeApp/src/jvmMain/resources/engines/swift/LICENSES/`.

## License

This project is licensed under the [GNU GPL v3](LICENSE). The bundled third-party
engines keep their own licenses (Xray: MPL-2.0 · Aether: AGPL-3.0 · wintun:
GPL-2.0-style · URnetwork SDK: per its repository) — their notices are bundled
verbatim alongside the binaries.

## Disclaimer

KUVA VPN is a neutral networking tool. You are responsible for complying with the
laws of your jurisdiction when using it.
