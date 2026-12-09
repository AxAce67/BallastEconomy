#!/bin/sh
# The web pages' sign-in and rules, with links from web-links.mjs: Alice is an admin, Bob is not.
#   e2e/web.sh <base url> <Alice's link> <Bob's link>
U=$1; A=$2; B=$3; T=$(mktemp -d)
st() { curl -s -o /dev/null -w "%{http_code}" "$@"; }
check() { if [ "$2" = "$3" ]; then echo "[check] $1: true"; else echo "[check] $1: false (got $2, wanted $3)"; fi; }
check "no session, no answers" "$(st $U/api/me)" 401
check "a link signs in" "$(curl -s -o /dev/null -c $T/a -w '%{redirect_url}' "$A")" "$U/"
check "a link works once" "$(curl -s -o /dev/null -c $T/x -w '%{redirect_url}' "$A")" "$U/?signin=expired"
curl -s -o /dev/null -c $T/b "$B"
check "signed in" "$(st -b $T/a $U/api/me)" 200
check "changes need the header" "$(st -X POST -b $T/a $U/api/admin/fix)" 403
check "admin pages are for admins" "$(st -b $T/b $U/api/admin)" 403
check "admin changes are for admins" "$(st -X POST -H 'X-Ballast: 1' -b $T/b $U/api/admin/fix)" 403
check "admins can see them" "$(st -b $T/a $U/api/admin)" 200
check "nothing outside the page is served" "$(curl -s $U/../config.yml | head -c 15)" "<!DOCTYPE html>"
check "the page may not be framed" "$(curl -s -D - -o /dev/null $U/ | grep -ci 'frame-ancestors .none.')" 1
curl -s -o /dev/null -X POST -H 'X-Ballast: 1' -b $T/b $U/api/logout
check "signing out ends the session" "$(st -b $T/b $U/api/me)" 401
rm -rf $T
