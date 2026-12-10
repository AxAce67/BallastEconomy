#!/bin/sh
# Buying and listing from the web, with links from web-market.mjs. Needs jq.
#   e2e/web-market.sh <base url> <Alice's link> <Bob's link>
U=$1; T=$(mktemp -d)
curl -s -o /dev/null -X POST -H "X-Ballast: 1" -c $T/a "$2"; curl -s -o /dev/null -X POST -H "X-Ballast: 1" -c $T/b "$3"
get() { curl -s -b $T/$1 "$U/api/$2"; }
post() { curl -s -X POST -H 'X-Ballast: 1' -b $T/$1 "$U/api/$2"; }
check() { if [ "$2" = "$3" ]; then echo "[check] $1: true"; else echo "[check] $1: false (got $2, wanted $3)"; fi; }
check "dying cost Alice 10%" "$(get a me | jq -r .balance.amount)" 4500
check "and the history says so" "$(get a history | jq -r '.[0].reason')" DEATH
ID=$(get a 'market?sort=newest' | jq -r '.listings[0].id')
check "Bob can't buy his own" "$(post b "market/buy?id=$ID" | jq -r .result)" own
check "Alice buys on the web" "$(post a "market/buy?id=$ID" | jq -r .result)" ok
check "only once" "$(post a "market/buy?id=$ID" | jq -r .result)" gone
check "she paid 90" "$(get a me | jq -r .balance.amount)" 4410
check "Bob got 90 less the fee" "$(get b me | jq -r .balance.amount)" 386
MAIL=$(get a mail | jq -r '.[0].id')
check "the diamonds wait in her mailbox" "$(get a mail | jq -r '.[0].note')" "Diamond ×3"
check "Bob can't list her mail" "$(post b "market/sell?mail=$MAIL&price=200" | jq -r .result)" gone
check "a price must be given" "$(post a "market/sell?mail=$MAIL&price=0" | jq -r .result)" price
check "Alice lists them from the mailbox" "$(post a "market/sell?mail=$MAIL&price=200" | jq -r .result)" ok
check "the mailbox is empty" "$(get a mail | jq -r length)" 0
check "the listing is hers" "$(get a market/mine | jq -r '.[0].price.amount')" 200
check "the listing fee was paid" "$(get a me | jq -r .balance.amount)" 4408
L=$(get a market/mine | jq -r '.[0].id')
check "Bob can't take it down" "$(post b "market/cancel?id=$L" | jq -r .result)" gone
check "she takes it down" "$(post a "market/cancel?id=$L" | jq -r .result)" ok
check "and it's back in the mailbox" "$(get a mail | jq -r length)" 1
check "changes need the header" "$(curl -s -o /dev/null -w '%{http_code}' -X POST -b $T/a "$U/api/market/buy?id=1")" 403
check "signed in with the market allowed" "$(get b me | jq -r .market)" true
check "fees show in the admin page" "$(get a admin | jq -r '[.readings[] | select(.key=="fees")] | length')" 1
rm -rf $T
