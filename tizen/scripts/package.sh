#!/bin/bash
# Signs dist/ into TakeoutFM.wgt with the Samsung certificate profile (tizen/README.md).
# PROFILE picks the profile (default TakeoutFM).
set -euo pipefail
cd "$(dirname "$0")/.."
TIZEN="${TIZEN_STUDIO:-$HOME/tizen-studio}/tools/ide/bin/tizen"
rm -f dist/*.wgt
"$TIZEN" package -t wgt -s "${PROFILE:-TakeoutFM}" -- dist >/dev/null
mv dist/*.wgt TakeoutFM.wgt
echo "package: TakeoutFM.wgt"
