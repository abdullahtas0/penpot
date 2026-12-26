#!/usr/bin/env bash
# Motoru bu depodan derler: penpot.js (library/offline), render-wasm ve fontlar. Yalnız Apple `container` gerekir.
exec "$(cd "$(dirname "$0")" && pwd -P)/../../docker/single/build.sh" pen
