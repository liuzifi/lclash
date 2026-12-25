#!/usr/bin/env bash
set -euo pipefail
work=$(mktemp -d)
trap 'rm -f "$work/libcore.so" "$work/libclash.so"; rmdir "$work"' EXIT
for apk in "$@"; do
  for lib in libcore.so libclash.so; do
    unzip -p "$apk" "lib/arm64-v8a/$lib" > "$work/$lib"
  done
  readelf -d "$work/libcore.so" | grep -F 'Shared library: [libclash.so]'
  for symbol in quickSetup invokeMethod startTUN; do
    readelf --dyn-syms -W "$work/libcore.so" | grep -E "UND +${symbol}$"
    readelf --dyn-syms -W "$work/libclash.so" | grep -E "FUNC +GLOBAL +DEFAULT +[0-9]+ +${symbol}$"
  done
done
