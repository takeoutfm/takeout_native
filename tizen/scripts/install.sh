#!/bin/bash
# Installs TakeoutFM.wgt on the TV and starts it. TV is its address (default the first sdb
# device); the TV must be in Developer Mode with this PC's address (tizen/README.md).
set -euo pipefail
cd "$(dirname "$0")/.."
TOOLS="${TIZEN_STUDIO:-$HOME/tizen-studio}/tools"
SERIAL="${TV:-$("$TOOLS/sdb" devices | awk 'NR > 1 && $2 == "device" { print $1; exit }')}"
[ -n "$SERIAL" ] || { echo "no TV: sdb connect <address> first" >&2; exit 1; }
"$TOOLS/ide/bin/tizen" install -s "$SERIAL" -n TakeoutFM.wgt | grep -E "successfully|rror"
"$TOOLS/ide/bin/tizen" run -s "$SERIAL" -p TakeoutFM1.TakeoutFM | tail -1
