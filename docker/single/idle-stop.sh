#!/bin/bash
# Stops a Penpot that nobody has used for IDLE_MIN minutes (30). The data stays; `penpot.sh start` opens it again.
# usage: idle-stop.sh install | uninstall     launchd runs it every 5 minutes; log ~/Library/Logs/penpot-idle.log
#   PENPOT_HOLD=<folder>  a file job-* there, newer than 3 hours, keeps Penpot open
export PATH=/usr/local/bin:/opt/homebrew/bin:/usr/bin:/bin
HERE="$(cd "$(dirname "$0")" && pwd -P)"
ID=local.penpot-idle PLIST="$HOME/Library/LaunchAgents/local.penpot-idle.plist"
case "${1:-}" in
  install)
    mkdir -p "$HOME/Library/LaunchAgents"
    rm -f "$PLIST"
    plutil -create xml1 "$PLIST"
    plutil -insert Label -string "$ID" "$PLIST"
    plutil -insert ProgramArguments -json '["/bin/bash"]' "$PLIST"
    plutil -insert ProgramArguments.1 -string "$HERE/idle-stop.sh" "$PLIST"
    plutil -insert EnvironmentVariables -json '{}' "$PLIST"
    plutil -insert EnvironmentVariables.PENPOT_HOLD -string "${PENPOT_HOLD:-}" "$PLIST"
    plutil -insert StartInterval -integer 300 "$PLIST"
    plutil -insert ProcessType -string Background "$PLIST"
    for k in StandardOutPath StandardErrorPath; do plutil -insert $k -string "$HOME/Library/Logs/penpot-idle.log" "$PLIST"; done
    launchctl bootout "gui/$(id -u)/$ID" 2>/dev/null; launchctl bootstrap "gui/$(id -u)" "$PLIST"; exit ;;
  uninstall) launchctl bootout "gui/$(id -u)/$ID"; rm -f "$PLIST"; exit ;;
esac
BOX="${PENPOT_NAME:-penpot}-all"
pgrep -qf "container-runtime-linux.*$BOX" || exit 0
[ -n "${PENPOT_HOLD:-}" ] && [ -n "$(find "$PENPOT_HOLD" -name 'job-*' -mmin -180 2>/dev/null | head -1)" ] && exit 0
# Seconds since the web server last wrote a line, and since the machine started
age=$(container exec "$BOX" sh -c 'echo $(( $(date +%s) - $(stat -c %Y /log/frontend.log) ))' 2>/dev/null) || exit 0
[ "${age:-0}" -ge $(( ${IDLE_MIN:-30} * 60 )) ] || exit 0
echo "$(date '+%F %T') idle for $((age / 60)) min, stopping"
"$HERE/penpot.sh" stop
