#!/bin/bash
cd "$(dirname "$0")/.."; mkdir -p build/capturas
ID=$(xcrun simctl list devices available -j | python3 -c "
import json,sys
d=json.load(sys.stdin)['devices']; c=[(k,x['name'],x['udid']) for k,v in d.items() if 'iOS' in k for x in v if x['name'].startswith('iPhone')]
print(sorted(c,key=lambda t:('Pro' in t[1] and 'Max' not in t[1],t[0]))[-1][2])")
xcrun simctl boot $ID & xcodebuild build -project Finanzas.xcodeproj -scheme Finanzas -destination "id=$ID" -derivedDataPath build/dd -quiet CODE_SIGNING_ALLOWED=NO; xcrun simctl bootstatus $ID -b >/dev/null
xcrun simctl install $ID build/dd/Build/Products/Debug-iphonesimulator/Finanzas.app
sleep 60
for s in evolution history portfolio history; do
  xcrun simctl terminate $ID com.javier.finanzas.ios 2>/dev/null; P=$(xcrun simctl launch $ID com.javier.finanzas.ios -demo -screen $s | awk '{print $2}')
  for t in 1 2 3; do sleep 15; ps -o %cpu=,time= -p $P; xcrun simctl io $ID screenshot build/capturas/$s-$t.png >/dev/null 2>&1; sips -Z 700 build/capturas/$s-$t.png >/dev/null; done
  echo "== $s"; [ $s = history ] && sample $P 2 -mayDie 2>/dev/null | grep -A70 "Call graph" | cut -c1-190
done
ls ~/Library/Logs/DiagnosticReports | tail
