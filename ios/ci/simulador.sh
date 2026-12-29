#!/bin/bash
# Pruebas y capturas con datos inventados.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
ID=$(xcrun simctl list devices available -j | python3 -c "
import json,sys
d=json.load(sys.stdin)['devices']; c=[(k,x['name'],x['udid']) for k,v in d.items() if 'iOS' in k for x in v if x['name'].startswith('iPhone')]
print(sorted(c,key=lambda t:('Pro' in t[1] and 'Max' not in t[1],t[0]))[-1][2])")
xcodebuild test -project Finanzas.xcodeproj -scheme Finanzas -destination "id=$ID" -derivedDataPath build/dd CODE_SIGNING_ALLOWED=NO > build/pruebas.log 2>&1 || { grep -E "error:|TEST|failed" build/pruebas.log | sort -u | head -60; exit 1; }
grep -E "PANTALLA|Executed" build/pruebas.log
[ "${1:-}" = capturas ] || exit 0
mkdir -p build/capturas
xcrun simctl boot "$ID" 2>/dev/null || true; xcrun simctl bootstatus "$ID" -b >/dev/null
xcrun simctl install "$ID" build/dd/Build/Products/Debug-iphonesimulator/Finanzas.app
for s in home portfolio evolution history week news asset fund buy trade search settings widgets; do
  xcrun simctl terminate "$ID" com.javier.finanzas.ios 2>/dev/null || true
  xcrun simctl launch "$ID" com.javier.finanzas.ios -demo -screen $s >/dev/null; sleep 25
  xcrun simctl io "$ID" screenshot "build/capturas/$s.png" >/dev/null 2>&1; sips -Z 1100 "build/capturas/$s.png" >/dev/null
done
xcrun simctl ui "$ID" appearance dark; xcrun simctl terminate "$ID" com.javier.finanzas.ios || true
xcrun simctl launch "$ID" com.javier.finanzas.ios -demo -screen home >/dev/null; sleep 25; xcrun simctl io "$ID" screenshot build/capturas/home_oscuro.png >/dev/null 2>&1; sips -Z 1100 build/capturas/home_oscuro.png >/dev/null
