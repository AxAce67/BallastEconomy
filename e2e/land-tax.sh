#!/bin/sh
# Tax collection, after land-more.mjs has left Alice's and Bob's land: Alice's tax falls due and is paid for a day;
# Bob, broke and 8 days behind, loses his land. The server must be restarted between the database change and the
# collection, as it keeps land in memory.
#   e2e/land-tax.sh <economy.db> <server console file> <command that restarts the server>
DB=$1; CMDS=$2; RESTART=$3
q() { sqlite3 "$DB" "$1"; }
owner() { echo "owner = (SELECT id FROM ballast_accounts WHERE name = '$1')"; }
NOW=$(($(date +%s) * 1000))
q "UPDATE ballast_claims SET paid_until = $((NOW - 3600000)) WHERE $(owner Alice)"
q "UPDATE ballast_claims SET paid_until = $((NOW - 8 * 86400000)) WHERE $(owner Bob)"
q "UPDATE ballast_accounts SET balance = 0 WHERE name = 'Bob'"
A0=$(q "SELECT balance FROM ballast_accounts WHERE name = 'Alice'")
P0=$(q "SELECT paid_until FROM ballast_claims WHERE $(owner Alice)")
$RESTART >/dev/null
echo "land collect" >> "$CMDS"; sleep 4
A1=$(q "SELECT balance FROM ballast_accounts WHERE name = 'Alice'")
P1=$(q "SELECT paid_until FROM ballast_claims WHERE $(owner Alice)")
TAX=$(q "SELECT amount FROM ballast_ledger WHERE note = 'tax:' ORDER BY id DESC LIMIT 1")
[ "$((A0 - A1))" = "$TAX" ] && [ "$((P1 - P0))" = 86400000 ] && echo "[check] Alice paid a day's tax ($TAX): true" || echo "[check] Alice paid a day's tax: false"
[ "$(q "SELECT COUNT(*) FROM ballast_claims WHERE $(owner Bob)")" = 0 ] && echo "[check] Bob's land was let go: true" || echo "[check] Bob's land was let go: false"
