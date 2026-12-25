#!/usr/bin/env bash
# Motoru bu depodan derler: penpot.js (library/offline), render-wasm ve fontlar. penpot-dev kabı gerekir; sonunda durdurulur.
set -euo pipefail
cd "$(cd "$(dirname "$0")" && pwd -P)"
SRC="$(git rev-parse --show-toplevel)"
WASM="${PEN_WASM:-$HOME/Projects/penpot/.local-2-20/exporter/resources/wasm}"   # Penpot derlemesinin render-wasm çıktısı
GEN=exporter/src/app/wasm/shared.js   # derlemede üretilir, depoda yok
[ -f "$SRC/$GEN" ] || cp "$HOME/Projects/penpot/.local-2-20/$GEN" "$SRC/$GEN"
[ -e "$SRC/library/node_modules" ] || ln -s ../../.local-2-20/frontend/node_modules "$SRC/library/node_modules"
was=$(container inspect penpot-dev | grep -c '"running"' || true)
[ "$was" -gt 0 ] || container start penpot-dev >/dev/null
trap '[ "$was" -gt 0 ] || container stop penpot-dev >/dev/null' EXIT
sleep 2
"$HOME/Projects/penpot-local/bin/dx.sh" "$(basename "$SRC")/library" "clojure -M:dev:offline:shadow-cljs release offline" 2>&1 | grep -v Downloading
cp "$SRC/library/target/offline/penpot.js" .
[ -f render-wasm.wasm ] || cp "$WASM"/render-wasm.js "$WASM"/render-wasm.wasm .
[ -d fonts ] || { mkdir fonts; cp "$SRC"/frontend/resources/fonts/sourcesanspro-*.ttf fonts/; }
