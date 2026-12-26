#!/usr/bin/env bash
# Compiles this branch and builds the image of penpot.sh. Needs only Apple `container`.
# usage: build.sh                                      everything
#        build.sh frontend|backend|exporter|mcp|pen    compile one part
#        build.sh image                                only the image, from bundles/
# Logs: bundles/<part>.log
set -euo pipefail
cd "$(cd "$(dirname "$0")" && pwd -P)"
ROOT="$(cd ../.. && pwd -P)"
VER="${PENPOT_VERSION:-2.20.0}"
IMAGE="${PENPOT_IMAGE:-penpot-local/single:latest}"
DEVENV="docker.io/penpotapp/devenv:latest"
HOME_VOLUME=penpot-build-home # the downloads of Maven, pnpm and cargo stay here
mkdir -p bundles

# dev <folder> <command>: runs in a machine with the tools of Penpot, deleted at the end
dev() {
  container run --rm --name "penpot-build-$$" -c "${BUILD_CPUS:-6}" -m "${BUILD_MEMORY:-6G}" \
    -v "$HOME_VOLUME:/home/penpot" -v "$ROOT:/home/penpot/penpot" \
    -e "EXTERNAL_UID=$(id -u)" -e JAVA_OPTS=-Djava.net.preferIPv4Stack=true \
    -w "/home/penpot/penpot/$1" "$DEVENV" sudo -EH -u penpot bash -lc "$2"
}

# canvas gives up on a slow download after 30 s; what already came down is kept for the next try
INSTALL='for i in 1 2 3 4; do pnpm install && break; done'

frontend() {
  dev frontend "$INSTALL; ./scripts/build $VER"
  rsync -a --delete --exclude js/config.js --exclude /plugins "$ROOT/frontend/target/dist/" bundles/frontend/
  mkdir -p bundles/frontend/plugins/mcp
  rsync -a "$ROOT/frontend/target/dist/plugins/mcp/" bundles/frontend/plugins/mcp/
  test -f bundles/frontend/csp-script-hashes.txt
}
backend() {
  dev backend "./scripts/build $VER"
  mkdir -p bundles/backend; cp "$ROOT/backend/target/dist/penpot.jar" bundles/backend/
}
exporter() {
  dev exporter "$INSTALL; ./scripts/build $VER"
  mkdir -p bundles/exporter; cp "$ROOT"/exporter/target/app.js* bundles/exporter/
}
mcp() {
  dev mcp "pnpm -r --filter '!mcp-plugin' --filter '!mcp-browser-extension' install && pnpm -r --filter mcp-server run build:server"
  # copied here: Node can't copy folders into a folder shared with the Mac
  local S="$ROOT/mcp/packages/server"; rm -rf "$S/dist/static" "$S/dist/data"; cp -R "$S/src/static" "$S/data" "$S/dist/"
  rsync -a --delete "$ROOT/mcp/packages/server/dist/" bundles/mcp/
}
# The engine of pen/. It uses the render-wasm that the exporter compiles.
pen() {
  [ -f "$ROOT/exporter/resources/wasm/render-wasm.wasm" ] || exporter
  dev library "$INSTALL; clojure -M:dev:offline:shadow-cljs release offline"
  cp "$ROOT/library/target/offline/penpot.js" "$ROOT"/exporter/resources/wasm/render-wasm.{js,wasm} "$ROOT/pen/engine/"
  mkdir -p "$ROOT/pen/engine/fonts"; cp "$ROOT"/frontend/resources/fonts/sourcesanspro-*.ttf "$ROOT/pen/engine/fonts/"
}
image() {
  container build -c 4 -m 4G -t "$IMAGE" --build-arg "VER=$VER" .
  container builder stop
}

container system status >/dev/null 2>&1 || container system start
container volume list | awk 'NR>1{print $1}' | grep -qx "$HOME_VOLUME" || container volume create "$HOME_VOLUME" >/dev/null
[ $# -gt 0 ] || set -- frontend backend exporter mcp pen image
for part in "$@"; do
  case "$part" in frontend | backend | exporter | mcp | pen | image) ;; *) sed -n 2,6p "$0"; exit 2 ;; esac
  t=$SECONDS; echo "$part ..."
  # a new shell: errexit doesn't work in a function that an `if` calls
  if [ "${PART:-}" = "$part" ]; then "$part"; else
    PART="$part" bash "$PWD/build.sh" "$part" >"bundles/$part.log" 2>&1 || { tail -25 "bundles/$part.log"; echo "FAILED: $part, see $PWD/bundles/$part.log"; exit 1; }
  fi
  echo "$part ok, $((SECONDS - t)) s"
done
