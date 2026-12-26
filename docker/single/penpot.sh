#!/usr/bin/env bash
# Penpot on a Mac with Apple `container` (no Docker), in ONE machine.
# usage: penpot.sh start|stop|restart|status
#        penpot.sh logs [postgres|valkey|mcp|backend|frontend|exporter]
#        penpot.sh backup <folder>     the database, the uploaded files and the keys
#        penpot.sh restore <folder>    replaces ALL the data with that backup
#   PENPOT_NAME=other PENPOT_PORT=9011  a second copy with its own data
#
# The container is recreated on every start; the data lives in the volume
# <name>-postgres-data and in the folder ~/.local/share/<name>/assets, and the
# keys in ~/.config/<name>. build.sh makes the image.
set -euo pipefail

NAME="${PENPOT_NAME:-penpot}" PORT="${PENPOT_PORT:-9010}"
IMAGE="${PENPOT_IMAGE:-penpot-local/single:latest}"
CFG="$HOME/.config/$NAME" RUN="$HOME/.config/$NAME/run"
BOX="$NAME-all"
VOLUME="$NAME-postgres-data"
ASSETS="$HOME/.local/share/$NAME/assets"
PUBLIC_URI="http://localhost:$PORT"
# The machine never takes more than this from the Mac
MEMORY="${PENPOT_MEMORY:-2G}"
FLAGS="enable-registration enable-login-with-password disable-email-verification disable-secure-session-cookies enable-mcp enable-access-tokens disable-admin-console"
JVM="-Xms64m -Xmx${PENPOT_HEAP:-512m} -XX:+UseSerialGC -XX:MaxHeapFreeRatio=30 -XX:MinHeapFreeRatio=10 -Dpenpot.schema.generators=false"

log() { printf '[%s] %s\n' "$NAME" "$*"; }
exists() { container inspect "$1" >/dev/null 2>&1 && [ "$(container inspect "$1")" != "[]" ]; }

write_env() {
  mkdir -p "$RUN" "$ASSETS"
  chmod 700 "$CFG" "$RUN"
  local secret dbpw f
  for f in secret_key db_password; do # made once, on the first start
    [ -s "$CFG/$f" ] || (umask 077; openssl rand -hex 32 >"$CFG/$f")
  done
  secret="$(cat "$CFG/secret_key")"
  dbpw="$(cat "$CFG/db_password")"
  (umask 077; cat >"$RUN/all.env" <<EOF
POSTGRES_INITDB_ARGS=--data-checksums
POSTGRES_DB=penpot
POSTGRES_USER=penpot
POSTGRES_PASSWORD=$dbpw
PGDATA=/var/lib/postgresql/data/pgdata
PENPOT_SECRET_KEY=$secret
PENPOT_DATABASE_PASSWORD=$dbpw
EOF
  )
}

start() {
  container system status >/dev/null 2>&1 || { log "starting container system service"; container system start; }
  container volume list | awk 'NR>1{print $1}' | grep -qx "$VOLUME" || container volume create "$VOLUME" >/dev/null
  write_env
  if exists "$BOX"; then stop; fi
  container run -d --init --name "$BOX" -c 4 -m "$MEMORY" --cap-add ALL \
    -p "127.0.0.1:$PORT:8080" \
    --env-file "$RUN/all.env" \
    -e "PENPOT_FLAGS=$FLAGS" \
    -e "PENPOT_PUBLIC_URI=$PUBLIC_URI" \
    -e "JVM_OPTS=$JVM" \
    -v "$VOLUME:/var/lib/postgresql/data" \
    -v "$ASSETS:/assets" \
    "$IMAGE" >/dev/null 2>&1 || { log "could not start $IMAGE"; return 1; }
  log "waiting for Penpot (after an update it migrates the database, can take ~1 min)"
  local i
  for ((i = 0; i < 360; i++)); do
    if curl -fsS -m 3 "$PUBLIC_URI/api/main/methods/get-profile" -o /dev/null 2>/dev/null; then
      log "ready: $PUBLIC_URI"
      return 0
    fi
    if container logs "$BOX" 2>/dev/null | grep ' ended, see '; then log "a part did not start"; return 1; fi
    sleep 1
  done
  log "WARNING: no answer within 6 min; check: $0 logs backend"
  return 1
}

stop() {
  if exists "$BOX"; then
    container stop -t 40 "$BOX" >/dev/null 2>&1 || true
    container rm -f "$BOX" >/dev/null 2>&1 || true
  fi
  log "stopped (data kept in volume $VOLUME and $ASSETS)"
}

status() {
  container list --all | awk -v b="$BOX" 'NR==1 || $1 == b'
  if curl -fsS -m 3 "$PUBLIC_URI/" -o /dev/null 2>/dev/null; then log "UI: $PUBLIC_URI (up)"; else log "UI: $PUBLIC_URI (down)"; fi
}

backup() {
  local to="${1:?folder}"
  exists "$BOX" || { log "start it first"; return 1; }
  (umask 077; mkdir -p "$to"
    container exec "$BOX" pg_dump -h 127.0.0.1 -U penpot -Fc penpot >"$to/penpot.dump"
    tar -C "$ASSETS" -cf "$to/assets.tar" .
    cp "$CFG/secret_key" "$to/secret_key")
  container exec -i "$BOX" pg_restore -l <"$to/penpot.dump" >/dev/null
  log "saved in $to (keep it private: it has the key of the sessions)"
}

restore() {
  local from="${1:?folder}"
  [ -s "$from/penpot.dump" ] || { log "no penpot.dump in $from"; return 1; }
  exists "$BOX" || start
  # into a new database, which takes the place of the old one only when all of it is in
  sql() { container exec "$BOX" psql -h 127.0.0.1 -U penpot -d postgres -qv ON_ERROR_STOP=1 "$@"; }
  sql -c 'DROP DATABASE IF EXISTS penpot_new' -c 'CREATE DATABASE penpot_new'
  container exec -i "$BOX" pg_restore -h 127.0.0.1 -U penpot -d penpot_new --no-owner --single-transaction <"$from/penpot.dump"
  sql -c 'DROP DATABASE penpot WITH (FORCE)' -c 'ALTER DATABASE penpot_new RENAME TO penpot'
  if [ -f "$from/assets.tar" ]; then tar -C "$ASSETS" -xf "$from/assets.tar"; elif [ -d "$from/assets" ]; then cp -R "$from/assets/." "$ASSETS/"; fi
  # without the key of the backup the sessions and the access tokens stop working
  [ ! -s "$from/secret_key" ] || (umask 077; cp "$from/secret_key" "$CFG/secret_key")
  stop; start
}

case "${1:-}" in
  start) start ;;
  stop) stop ;;
  restart) stop; start ;;
  status) status ;;
  logs) if [ -n "${2:-}" ]; then container exec "$BOX" tail -n "${LINES_MAX:-200}" "/log/${2#penpot-}.log"; else container logs "$BOX"; fi ;;
  backup) backup "${2:-}" ;;
  restore) restore "${2:-}" ;;
  *) sed -n 3,7p "$0" >&2; exit 2 ;;
esac
