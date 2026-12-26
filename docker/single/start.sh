#!/bin/bash
# Starts the six parts of Penpot in one machine and stops them in order.
# Logs: /log/<part>.log
K=/k; L=/log; mkdir -p $L; declare -A PID
for k in valkey mcp backend frontend exporter; do
  mkdir -p $K/$k/proc $K/$k/dev $K/$k/sys $K/$k/etc
  mount -t proc proc $K/$k/proc; mount -o rbind /dev $K/$k/dev; mount -o rbind /sys $K/$k/sys
  : >$L/$k.log; chmod 666 $L/$k.log # nginx opens its own log again, as another user
  cp /etc/resolv.conf /etc/hosts $K/$k/etc/; cp /usr/local/bin/gosu $K/$k/gosu
done
for k in backend frontend; do mkdir -p $K/$k/opt/data/assets; mount -o bind /assets $K/$k/opt/data/assets; done

# run <part> <user> <PATH> [NAME=value ...] -- <command ...>: only the given environment gets in
run() {
  local k=$1 u=$2 p=$3 e=(); shift 3
  while [ "$1" != -- ]; do e+=("$1"); shift; done; shift
  env -i "PATH=$p" LANG=C.UTF-8 LC_ALL=C.UTF-8 HOME=/tmp "${e[@]}" /usr/sbin/chroot $K/$k /gosu "$u" "$@" >>$L/$k.log 2>&1 &
  PID[$k]=$!
}
BIN=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
S=("PENPOT_FLAGS=$PENPOT_FLAGS" "PENPOT_PUBLIC_URI=$PENPOT_PUBLIC_URI" "PENPOT_SECRET_KEY=$PENPOT_SECRET_KEY" "PENPOT_REDIS_URI=redis://127.0.0.1/0")
MAX=(PENPOT_HTTP_SERVER_MAX_BODY_SIZE=367001600 PENPOT_HTTP_SERVER_MAX_MULTIPART_BODY_SIZE=367001600)

env -i "PATH=$BIN" LANG=en_US.utf8 "PG_MAJOR=$PG_MAJOR" "PGDATA=$PGDATA" "POSTGRES_INITDB_ARGS=$POSTGRES_INITDB_ARGS" "POSTGRES_DB=$POSTGRES_DB" "POSTGRES_USER=$POSTGRES_USER" "POSTGRES_PASSWORD=$POSTGRES_PASSWORD" \
  docker-entrypoint.sh postgres -c listen_addresses=127.0.0.1 -c shared_buffers=48MB >>$L/postgres.log 2>&1 & PID[postgres]=$!
run valkey valkey $BIN -- valkey-server --bind 127.0.0.1 --dir /tmp --save "" --maxmemory 128mb --maxmemory-policy volatile-lfu
run mcp node $BIN PENPOT_MCP_LOG_LEVEL=info PENPOT_MCP_SERVER_HOST=127.0.0.1 -- \
  node -e 'const d="/opt/penpot/mcp";process.chdir(d);process.argv=[process.argv[0],d+"/index.js","--multi-user"];import(d+"/index.js")'
run exporter penpot /opt/imagick/bin:$BIN "${S[@]}" PENPOT_INTERNAL_URI=http://127.0.0.1:8080 PLAYWRIGHT_BROWSERS_PATH=/opt/penpot/browsers \
  PENPOT_WASM_WORKER_POOL_MIN=0 PENPOT_WASM_WORKER_POOL_MAX=1 MALLOC_ARENA_MAX=2 LANG=en_US.UTF-8 LC_ALL=en_US.UTF-8 -- /bin/bash -c 'cd /opt/penpot/exporter && exec node app.js'
run frontend penpot $BIN "${S[@]}" "${MAX[@]}" PENPOT_BACKEND_URI=http://127.0.0.1:6060 PENPOT_EXPORTER_URI=http://127.0.0.1:6061 \
  PENPOT_MCP_URI=http://127.0.0.1:4401 PENPOT_MCP_URI_WS=http://127.0.0.1:4402 PENPOT_HTTP_SERVER_WORKER_PROCESSES=1 PENPOT_HTTP_SERVER_WORKER_CONNECTIONS=1024 \
  PENPOT_DISABLE_IPV6_LISTEN=true -- /bin/bash /entrypoint.sh nginx -g 'daemon off;'
(until pg_isready -q -h 127.0.0.1 -U "$POSTGRES_USER"; do sleep 0.2; done)
run backend penpot /opt/jre/bin:/opt/imagick/bin:$BIN "${S[@]}" "${MAX[@]}" JAVA_HOME=/opt/jre TZ=Etc/UTC LD_LIBRARY_PATH=/opt/imagick/lib/deps \
  PENPOT_DATABASE_URI=postgresql://127.0.0.1/penpot PENPOT_DATABASE_USERNAME=penpot "PENPOT_DATABASE_PASSWORD=$PENPOT_DATABASE_PASSWORD" \
  PENPOT_OBJECTS_STORAGE_BACKEND=fs PENPOT_OBJECTS_STORAGE_FS_DIRECTORY=/opt/data/assets PENPOT_TELEMETRY_ENABLED=false \
  "JVM_OPTS=$JVM_OPTS" -- /bin/bash -c 'cd /opt/penpot/backend && exec /bin/bash run.sh'

stop() {
  trap '' TERM INT
  for k in frontend exporter mcp backend valkey; do kill -TERM ${PID[$k]} 2>/dev/null; done
  for i in $(seq 40); do kill -0 ${PID[backend]} 2>/dev/null || break; sleep 0.1; done
  kill -INT ${PID[postgres]} 2>/dev/null; wait ${PID[postgres]}; echo "stopped"; exit 0
}
trap stop TERM INT
while :; do
  for k in "${!PID[@]}"; do kill -0 ${PID[$k]} 2>/dev/null || { echo "$k ended, see /log/$k.log"; unset "PID[$k]"; }; done
  sleep 5 & wait $!
done
