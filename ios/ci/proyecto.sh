#!/bin/bash
# Genera el proyecto de Xcode con una versión fija de XcodeGen.
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d)
curl -fsSL --retry 5 -o "$T/x.zip" https://github.com/yonaskolb/XcodeGen/releases/download/2.44.1/xcodegen.zip
echo "a2e905fb68446e9bb4008cdfe2e13e3f176d0cbcca828b71770f8e53fca91b73  $T/x.zip" | shasum -a 256 -c -
unzip -q "$T/x.zip" -d "$T"
"$T/xcodegen/bin/xcodegen"
