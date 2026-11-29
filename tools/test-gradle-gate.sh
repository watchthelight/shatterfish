# usage: sh tools/test-gradle-gate.sh [path to a gradle-gate.sh] ; exits 0 when a waiting holder keeps its lock fresh.
# The gate removes a lock that nobody has touched for five minutes, because it belongs to a waiter
# that died. A holder that waits longer than that for room must therefore refresh its own lock.
# If it does not, a second waiter takes the lock, then a third, and all of them start together
# when room appears (2026-11-28: two watchdog trips in five minutes).
# The test gives the gate a cap of 0 so it is never admitted, ages its lock by ten minutes, and
# expects the lock to be fresh again within 70 seconds (the gate checks every 30).
# It uses its own state folder, so it does not disturb a gate that is in use.
GATE=${1:-$(dirname "$0")/gradle-gate.sh}
T=$(mktemp -d)
export SF_STATE=$T
echo 0 > "$T/gw.cap"
sh "$GATE" &
G=$!
trap 'kill $G 2>/dev/null; rm -rf "$T"' EXIT
stale() { [ -n "$(find "$T/gw.lock" -maxdepth 0 -mmin +5 2>/dev/null)" ]; }
n=0
until [ -d "$T/gw.lock" ] || [ $n -ge 20 ]; do sleep 1; n=$((n+1)); done
[ -d "$T/gw.lock" ] || { echo "FAIL: the gate never took the lock"; exit 1; }
touch -d '10 minutes ago' "$T/gw.lock"
n=0
while stale && [ $n -lt 70 ]; do sleep 5; n=$((n+5)); done
if stale; then
  echo "FAIL: the holder waited $n s without refreshing its lock; another waiter would take it"
  exit 1
fi
echo "PASS: the holder refreshed its lock within $n s"
