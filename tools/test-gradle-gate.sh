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

# Third check (the early release): the gate holds its lock after it opens so the caller's job shows in the next check,
# and lets go early when that job has come and gone. It remembers which gradle-wrapper JVMs were alive at the admit,
# and from SF_GATE_HOLD_MIN seconds on releases when no wrapper born after the admit is alive; it never holds past
# SF_GATE_HOLD_MAX seconds, and it holds that long when the wrapper probe gives no answer. 2026-11-29: a story agent ran
# 11 four-second tests behind the gate and paid 180 s of lock each. The machine probes are replaced through
# SF_GATE_STATE_CMD and SF_GATE_WRAPPERS_CMD, because CI has no PowerShell; times are short (2, 10 and 1 s).
kill $G 2>/dev/null; G=
FAILS=0
bad() { echo "FAIL: $1"; FAILS=$((FAILS+1)); }
now() { date +%s; }
# probe DIR FIRST LATER: the wrapper probe of a case, written before the gate starts so no timing of the test matters.
# The gate's first call (the baseline at the admit) gets FIRST, every later call gets the current content of DIR/later.
probe() {
  mkdir -p "$1"; printf '%s\n' "$2" > "$1/first"; printf '%s\n' "$3" > "$1/later"
  printf '%s\n' "if [ ! -e '$1/asked' ]; then : > '$1/asked'; cat '$1/first'; else cat '$1/later'; fi" > "$1/probe.sh"
}
# admit DIR: start a gate on its own state folder, wait until it has opened and exited, with the hold running behind it
admit() {
  mkdir -p "$1"; echo 2 > "$1/gw.cap"
  SF_STATE=$1 SF_GATE_STATE_CMD='echo 0 1 64 50' SF_GATE_WRAPPERS_CMD="sh $1/probe.sh" \
    SF_GATE_HOLD_MIN=2 SF_GATE_HOLD_MAX=10 SF_GATE_HOLD_POLL=1 sh "$GATE" > "$1/out" 2>&1 &
  A=$!; n=0
  while kill -0 $A 2>/dev/null && [ $n -lt 25 ]; do sleep 1; n=$((n+1)); done
  if kill -0 $A 2>/dev/null; then bad "the gate did not open within 25 s ($1)"; kill $A 2>/dev/null; fi
  A=
  [ -d "$1/gw.lock" ] || bad "the gate left no lock after it opened ($1)"
  T0=$(now)
}
# since: whole seconds since the admit
since() { echo $(( $(now) - T0 )); }
# gone_by DIR LIMIT: wait until the lock is gone or LIMIT seconds after the admit; prints the second it was seen gone, or "held"
gone_by() {
  while [ -d "$1/gw.lock" ] && [ "$(since)" -lt "$2" ]; do sleep 1; done
  if [ -d "$1/gw.lock" ]; then echo held; else since; fi
}
# held_at DIR SECOND: sleep until SECOND after the admit, then succeed when the lock is still there
held_at() { while [ "$(since)" -lt "$2" ]; do sleep 1; done; [ -d "$1/gw.lock" ]; }

D=$T/c1; probe "$D" ok ok; admit "$D"
r=$(gone_by "$D" 5)
if [ "$r" = held ]; then bad "no wrapper after the admit: the lock was still held 5 s later (minimum 2 s, maximum 10 s)"
else echo "PASS: no wrapper after the admit: the lock was released after $r s"; fi

D=$T/c2; probe "$D" ok "ok 111"; admit "$D"
if held_at "$D" 6; then echo "PASS: a wrapper born after the admit and still alive: the lock is held past the minimum"
else bad "a wrapper born after the admit is alive, but the lock was released before the maximum"; fi
r=$(gone_by "$D" 14)
if [ "$r" = held ]; then bad "a live wrapper held the lock past the maximum (10 s)"
else echo "PASS: a live wrapper held the lock to the maximum, gone after $r s"; fi

D=$T/c3; probe "$D" ok "ok 111"; admit "$D"
sleep 4; echo ok > "$D/later"
r=$(gone_by "$D" 8)
if [ "$r" = held ]; then bad "the wrapper born after the admit ended at 4 s, but the lock was still held at 8 s"
else echo "PASS: the wrapper ended at 4 s and the lock was released after $r s"; fi

D=$T/c4; probe "$D" "" ""; admit "$D"
if held_at "$D" 6; then echo "PASS: the wrapper probe printed nothing: the lock is held past the minimum"
else bad "the wrapper probe printed nothing, yet the lock was released before the maximum"; fi
r=$(gone_by "$D" 14)
if [ "$r" = held ]; then bad "the lock was held past the maximum (10 s) when the probe printed nothing"
else echo "PASS: the wrapper probe printed nothing: the lock went at the maximum, after $r s"; fi

D=$T/c4b; probe "$D" ok ""; admit "$D"
if held_at "$D" 6; then echo "PASS: the probe was readable at the admit and then printed nothing: the lock is held past the minimum"
else bad "the probe went silent after the admit, yet the lock was released before the maximum"; fi
r=$(gone_by "$D" 14)
if [ "$r" = held ]; then bad "the lock was held past the maximum (10 s) when the probe went silent"
else echo "PASS: the probe went silent after the admit: the lock went at the maximum, after $r s"; fi

D=$T/c5; probe "$D" "ok 999" "ok 999"; admit "$D"
r=$(gone_by "$D" 5)
if [ "$r" = held ]; then bad "a wrapper alive before the admit held the lock (it is not ours)"
else echo "PASS: a wrapper alive before the admit does not hold the lock, released after $r s"; fi

[ $FAILS -eq 0 ] || { echo "$FAILS check(s) of the early release failed"; exit 1; }
