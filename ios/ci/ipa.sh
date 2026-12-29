#!/bin/bash
# Genera un .ipa sin firma de Apple: la pone Sideloadly con el Apple ID de quien lo instala.
set -euo pipefail
cd "$(dirname "$0")/.."
xcodebuild build -project Finanzas.xcodeproj -scheme Finanzas -configuration Release -sdk iphoneos -destination 'generic/platform=iOS' -derivedDataPath build/rel -quiet \
  CODE_SIGNING_ALLOWED=NO MARKETING_VERSION="$1" CURRENT_PROJECT_VERSION="${1##*.}"
APP=build/rel/Build/Products/Release-iphoneos/Finanzas.app
test -d "$APP/PlugIns/FinanzasWidget.appex"
# firma local, solo para que el instalador sepa qué permisos pide cada parte (grupo compartido con los widgets)
codesign -f -s - --entitlements Widget/Widget.entitlements "$APP/PlugIns/FinanzasWidget.appex"
codesign -f -s - --entitlements App/Finanzas.entitlements "$APP"
codesign -d --entitlements - "$APP" 2>/dev/null | grep -a -q group.com.javier.finanzas
# los datos de ejemplo no deben viajar en la versión instalable
! strings "$APP/Finanzas" | grep -q "Rocket Lab"
rm -rf build/Payload ../dist; mkdir -p build/Payload ../dist; cp -R "$APP" build/Payload/
(cd build && zip -qry "../../dist/finanzas-iphone-$1.ipa" Payload)
/usr/libexec/PlistBuddy -c "Print CFBundleShortVersionString" -c "Print CFBundleIdentifier" "$APP/Info.plist"; ls -la ../dist
