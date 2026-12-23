#!/bin/sh
# Twenty requests at once with the links from web-market.mjs: an item is sold, listed and taken back only once.
# Needs jq. Run it on a fresh server, instead of web-market.sh.
#   e2e/web-race.sh <base url> <Alice's link> <Bob's link>
U=$1; T=$(mktemp -d)
curl -s -o /dev/null -X POST -H "X-Ballast: 1" -c $T/a "$2"; curl -s -o /dev/null -X POST -H "X-Ballast: 1" -c $T/b "$3"
get() { curl -s -b $T/$1 "$U/api/$2"; }
check() { if [ "$2" = "$3" ]; then echo "[check] $1: true"; else echo "[check] $1: false (got $2, wanted $3)"; fi; }
many() { rm -f $T/r.*; for i in $(seq 20); do curl -s -X POST -H 'X-Ballast: 1' -b $T/$1 "$U/api/$2" > $T/r.$i & done; wait; cat $T/r.* | grep -o '"ok"' | wc -l | tr -d ' '; }
ID=$(get a 'market?sort=newest' | jq -r '.listings[0].id')
check "bought once" "$(many a "market/buy?id=$ID")" 1
check "paid once" "$(get a me | jq -r .balance.amount)" 4410
check "one parcel" "$(get a mail | jq -r length)" 1
MAIL=$(get a mail | jq -r '.[0].id')
check "listed once" "$(many a "market/sell?mail=$MAIL&price=200")" 1
check "one listing" "$(get a market/mine | jq -r length)" 1
check "one fee" "$(get a me | jq -r .balance.amount)" 4408
L=$(get a market/mine | jq -r '.[0].id')
many a "market/cancel?id=$L" > $T/n & many b "market/buy?id=$L" > /dev/null; wait
check "taken back or sold, not both" "$(( $(get a mail | jq -r length) + $(get b mail | jq -r length) ))" 1
rm -rf $T
