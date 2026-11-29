# usage: sh tools/test-gradle-gate.sh [path to a gradle-gate.sh] ; exits 0 when the gate refuses a command and a waiting holder keeps its lock fresh.
#
# First check (#496): the gate only waits and runs nothing, so a command given to it must be refused at once
# with exit 2, before the lock is taken. A gate that accepts it waits, exits 0 and starts no job, and the
# caller waits on an empty log. With a cap of 0 such a gate never returns, so the check gives it 15 seconds.
#
# Second check:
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
A=; G=
trap 'kill $A $G 2>/dev/null; rm -rf "$T"' EXIT
sh "$GATE" echo started > "$T/args.out" 2>&1 &
A=$!
n=0
while kill -0 $A 2>/dev/null && [ $n -lt 15 ]; do sleep 1; n=$((n+1)); done
if kill -0 $A 2>/dev/null; then
  echo "FAIL: given a command, the gate waited instead of refusing it"
  exit 1
fi
wait $A; rc=$?; A=
[ $rc -eq 2 ] || { echo "FAIL: given a command, the gate exited $rc, not 2"; exit 1; }
[ -d "$T/gw.lock" ] && { echo "FAIL: given a command, the gate took the lock"; exit 1; }
grep -q '^started' "$T/args.out" && { echo "FAIL: the gate ran the command it was given"; exit 1; }
grep -q 'gradle-gate.sh && ' "$T/args.out" || { echo "FAIL: the refusal does not show the right form"; exit 1; }
echo "PASS: a command given to the gate is refused with exit 2, before the lock"
sh "$GATE" &
G=$!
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
