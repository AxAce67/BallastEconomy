#!/usr/bin/env bash
# Runs the bot tests that need nothing but Paper and Ballast Economy, as CI does. Each gets a fresh world and database.
#
#   ./gradlew build && e2e/ci.sh
#   SERVER_VERSION=26.1.2 BOT_VERSION=26.1 e2e/ci.sh       another Paper; "purpur-26.3" for Purpur
#   SERVER_VERSION=26.3 E2E_TESTS= e2e/ci.sh               no bots: start, check the log, stop
#
# Downloads the server (checksum verified) into run/e2e/<version>/. Fails if a test does or if the server log shows
# an error. Requires: java 21+, node 20+ (npm ci in e2e/ first), curl, python3, sqlite3.
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PLUGIN_JAR="$(ls -t "$ROOT"/paper/build/libs/BallastEconomy-Paper-*.jar 2>/dev/null | head -1)"
[ -n "$PLUGIN_JAR" ] || { echo "Build first: ./gradlew build"; exit 2; }
SERVER_VERSION="${SERVER_VERSION:-1.21.1}"
export BOT_VERSION="${BOT_VERSION:-1.21.1}"
export PORT="${PORT:-25660}"
DIR="$ROOT/run/e2e/$SERVER_VERSION"
UA="BallastEconomy-e2e"
JAVA="${JAVA:-java}"
# E2E_TESTS="forms shop" runs only those; E2E_TESTS= (empty) none.
read -ra TESTS <<<"${E2E_TESTS-help web forms market shop trade orders auction land land-deals land-edges}"
LIMIT="$(command -v timeout >/dev/null && echo "timeout 300")"

get() { curl -fsSL --retry 3 --retry-all-errors -A "$UA" "$@"; }
sum() { # sum <256|md5> <file>
  if [ "$1" = md5 ]; then
    if command -v md5sum >/dev/null; then md5sum "$2" | cut -d' ' -f1; else md5 -q "$2"; fi
  elif command -v sha256sum >/dev/null; then sha256sum "$2" | cut -d' ' -f1; else shasum -a 256 "$2" | cut -d' ' -f1; fi
}
json() { python3 -c "import json,sys;print(json.load(sys.stdin)$1)"; }

mkdir -p "$DIR/plugins"
cd "$DIR" || exit 1
if [ ! -f paper.jar ]; then
  if [[ "$SERVER_VERSION" == purpur-* ]]; then
    v="${SERVER_VERSION#purpur-}"
    meta="$(get "https://api.purpurmc.org/v2/purpur/$v/latest")" || { echo "unknown Purpur $v"; exit 1; }
    url="https://api.purpurmc.org/v2/purpur/$v/$(json '["build"]' <<<"$meta")/download"
    kind=md5 want="$(json '["md5"]' <<<"$meta")"
  else
    meta="$(get "https://fill.papermc.io/v3/projects/paper/versions/$SERVER_VERSION/builds/latest")" || {
      echo "unknown Paper $SERVER_VERSION"; exit 1; }
    url="$(json '["downloads"]["server:default"]["url"]' <<<"$meta")"
    kind=256 want="$(json '["downloads"]["server:default"]["checksums"]["sha256"]' <<<"$meta")"
  fi
  get -o paper.jar.part "$url" || { echo "download failed: $url"; exit 1; }
  [ "$(sum "$kind" paper.jar.part)" = "$want" ] || { echo "checksum mismatch: $url"; exit 1; }
  mv paper.jar.part paper.jar
fi
cp "$PLUGIN_JAR" plugins/BallastEconomy.jar || exit 1
echo "eula=true" >eula.txt

SERVER_PID= TAIL_PID= RETRY_WAIT="${RETRY_WAIT:-30}"
launch() { # launch <name of the log>
  rm -rf world world_nether world_the_end plugins/BallastEconomy
  cat >server.properties <<PROPS
online-mode=false
server-port=$PORT
level-type=minecraft\:flat
generate-structures=false
difficulty=peaceful
spawn-monsters=false
spawn-protection=0
view-distance=5
simulation-distance=5
PROPS
  LOG="$DIR/$1.log"
  # Console commands come from a file the tests append to.
  : >cmds
  rm -f console
  mkfifo console
  tail -n0 -f cmds >console &
  TAIL_PID=$!
  "$JAVA" -Xmx2G -jar paper.jar --nogui <console >"$LOG" 2>&1 &
  SERVER_PID=$!
  for _ in $(seq 240); do
    grep -q 'Done (' "$LOG" && return 0
    kill -0 "$SERVER_PID" 2>/dev/null || break
    sleep 1
  done
  echo "server did not start"
  tail -50 "$LOG"
  return 1
}
stop() {
  [ -n "$SERVER_PID" ] || return 0
  echo stop >>"$DIR/cmds"
  for _ in $(seq 60); do kill -0 "$SERVER_PID" 2>/dev/null || break; sleep 1; done
  kill "$SERVER_PID" "$TAIL_PID" 2>/dev/null
  wait "$SERVER_PID" "$TAIL_PID" 2>/dev/null
  SERVER_PID=
}
# Paper downloads the plugin's libraries from Maven Central, which at times refuses for a moment (429).
start() { # start <name of the log>
  local try
  for try in 1 2 3; do
    launch "$1" || return 1
    grep -q 'Error resolving libraries' "$LOG" || return 0
    echo "the plugin's libraries could not be downloaded (try $try of 3)"
    stop
    [ "$try" = 3 ] || sleep $((RETRY_WAIT * try))
  done
  return 1
}
trap stop EXIT

failed=()
errors() { # errors <name of the log>
  if grep -nE 'Exception|SEVERE|NoSuch(Method|Field)Error|NoClassDefFound|Could not start' "$DIR/$1.log"; then
    echo "::error::errors in the server log ($1)"
    failed+=("$1 (server log)")
  fi
}

if [ ${#TESTS[@]} -eq 0 ]; then
  start start || exit 1
  grep -q 'Enabling BallastEconomy' "$LOG" || failed+=("not enabled")
  stop
  errors start
fi
for t in ${TESTS[@]+"${TESTS[@]}"}; do
  echo "::group::$t"
  start "$t" || exit 1
  (cd "$ROOT/e2e" && $LIMIT node "$t.mjs" "$DIR/cmds" "$DIR/plugins/BallastEconomy/economy.db") 2>&1 | tee "$DIR/$t.out"
  code=${PIPESTATUS[0]}
  stop
  echo "::endgroup::"
  # The older tests only print their checks.
  if [ "$code" != 0 ] || ! grep -q '^\[check\]' "$DIR/$t.out" || grep -E '^\[check\].*: .*false' "$DIR/$t.out"; then
    echo "::error::$t failed"
    failed+=("$t")
  fi
  errors "$t"
done
[ ${#failed[@]} -eq 0 ] && { echo "all ${#TESTS[@]} tests passed on $SERVER_VERSION"; exit 0; }
echo "failed: ${failed[*]}"
exit 1
