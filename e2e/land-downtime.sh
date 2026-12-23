#!/bin/sh
# A server stopped for ten days, after land-downtime.mjs: Alice, broke, keeps her land, and Bob's rent runs on for as
# long as was left. Then the land is overdue with the server running, and is let go.
#   e2e/land-downtime.sh <economy.db> <server console file> <command that restarts the server>
DB=$1; CMDS=$2; RESTART=$3
q() { sqlite3 -cmd '.timeout 3000' "$DB" "$1"; }
check() { if [ "$2" = "$3" ]; then echo "[check] $1: true"; else echo "[check] $1: false (got $2, wanted $3)"; fi; }
TEN=$((10 * 86400000)); NOW=$(($(date +%s) * 1000))
check "there is land with a tenant" "$(q "SELECT COUNT(*) FROM ballast_plots WHERE tenant IS NOT NULL")" 1
RENT=$(q "SELECT paid_until FROM ballast_plots")
# As if everything had happened ten days ago and the server stopped right after.
q "UPDATE ballast_claims SET paid_until = paid_until - $TEN; UPDATE ballast_plots SET paid_until = paid_until - $TEN; UPDATE ballast_accounts SET balance = 0"
q "UPDATE ballast_land_clock SET seen = seen - $TEN"
$RESTART >/dev/null
echo "land collect" >> "$CMDS"; sleep 4
check "the land is still there" "$(q "SELECT COUNT(*) FROM ballast_claims")" 1
OFF=$(( ($(q "SELECT COALESCE(MAX(paid_until), 0) FROM ballast_plots WHERE tenant IS NOT NULL") - RENT) / 60000 ))
[ "$OFF" -ge 0 ] && [ "$OFF" -le 5 ] && echo "[check] the tenant keeps the days that were left: true" || echo "[check] the tenant keeps the days that were left: false ($OFF minutes off)"
q "UPDATE ballast_claims SET paid_until = $((NOW - 8 * 86400000))"
$RESTART >/dev/null
echo "land collect" >> "$CMDS"; sleep 4
check "unpaid for 8 days with the server running, it is let go" "$(q "SELECT COUNT(*) FROM ballast_claims")" 0
