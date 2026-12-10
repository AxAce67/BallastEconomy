#!/usr/bin/env bash
# Starts a real Paper server of one version with the plugin, runs console commands, stops it, and fails if the
# plugin didn't enable or the log shows errors. Used by .github/workflows/new-paper.yml for new Paper versions.
#
#   PLUGIN_JAR=build/libs/Foo-1.0.jar PLUGIN_NAME=Foo .github/scripts/server-smoke.sh 26.4 "foo reload" "foo list"
#
# The server jar comes from PaperMC (checksum verified) into run/new-paper/<version>/. JAVA picks the JDK.
set -uo pipefail
V="$1"; shift
JAVA="${JAVA:-java}"
UA="AxAce67-new-paper-smoke"
DIR="run/new-paper/$V"
: "${PLUGIN_JAR:?set PLUGIN_JAR}" "${PLUGIN_NAME:?set PLUGIN_NAME}"
mkdir -p "$DIR/plugins"

meta="$(curl -fsSL -A "$UA" "https://fill.papermc.io/v3/projects/paper/versions/$V/builds/latest")" || { echo "unknown Paper version $V"; exit 1; }
url="$(python3 -c 'import json,sys;print(json.load(sys.stdin)["downloads"]["server:default"]["url"])' <<<"$meta")"
sum="$(python3 -c 'import json,sys;print(json.load(sys.stdin)["downloads"]["server:default"]["checksums"]["sha256"])' <<<"$meta")"
curl -fsSL -A "$UA" -o "$DIR/paper.jar" "$url" || { echo "download failed"; exit 1; }
[ "$(sha256sum "$DIR/paper.jar" | cut -d' ' -f1)" = "$sum" ] || { echo "checksum mismatch"; exit 1; }

cp $PLUGIN_JAR "$DIR/plugins/"
echo "eula=true" >"$DIR/eula.txt"
printf 'online-mode=false\nview-distance=4\nsimulation-distance=4\nserver-port=25690\n' >"$DIR/server.properties"
: >"$DIR/cmd.txt"
(cd "$DIR" && tail -f cmd.txt | "$JAVA" -Xms1G -Xmx2G -jar paper.jar nogui >server.log 2>&1) &

wait_for() { # pattern seconds
  for ((i = 0; i < $2; i++)); do grep -qE "$1" "$DIR/server.log" 2>/dev/null && return 0; sleep 1; done
  return 1
}
result=PASS
if wait_for 'Done \(' 300; then
  for c in "$@"; do echo "$c" >>"$DIR/cmd.txt"; sleep 3; done
else
  result="FAIL: the server did not start"
fi
echo stop >>"$DIR/cmd.txt"
wait_for "Disabling $PLUGIN_NAME" 60
sleep 5
pkill -f "tail -f cmd.txt" 2>/dev/null

log="$DIR/server.log"
if [ "$result" = PASS ]; then
  grep -q "Enabling $PLUGIN_NAME" "$log" || result="FAIL: $PLUGIN_NAME was not enabled"
  errors="$(grep -cE 'Exception|SEVERE|\[ERROR\]|Error occurred' "$log")"
  [ "$errors" = 0 ] || result="FAIL: $errors error lines in the log"
fi
grep -E 'Exception|SEVERE|\[ERROR\]|Error occurred' "$log" | head -20
echo "[$V] $result"
[ "$result" = PASS ]
