#!/bin/bash
# Builds libkuva-urnet.so (or a plain Android binary) for KUVAVpn Android.
# Usage (Windows, from MSYS2/Git Bash like MLMVPN's toolchain):
#   bash build.sh arm64 [out]
#   bash build.sh arm   [out]   (armeabi-v7a)
#   bash build.sh x64   [out]   (x86_64 emulator)
set -e
cd "$(dirname "$0")"

# EDIT THESE THREE LINES to your machine (same layout as the MLMVPN toolchain):
export GOROOT='I:\toolchains\go'
export PATH="/i/toolchains/go/bin:$PATH"
export GOCACHE='I:\toolchains\gocache'
export GOMODCACHE='I:\toolchains\gomodcache'
export GOTMPDIR='I:\toolchains\gotmp'

export CGO_ENABLED=0 GOOS=android
case "${1:-arm64}" in
  arm64) export GOARCH=arm64; abi=arm64-v8a ;;
  arm)   export GOARCH=arm;   abi=armeabi-v7a ;;
  x64)   export GOARCH=amd64; abi=x86_64 ;;
  *) echo "usage: bash build.sh arm64|arm|x64 [out]"; exit 1 ;;
esac
out="${2:-libkuvaurnet-$abi}"

start=$(date +%s)
go build -trimpath -ldflags "-s -w -checklinkname=0" -o "$out" .
echo "built $out in $(( $(date +%s) - start ))s, $(stat -c %s "$out") bytes"
