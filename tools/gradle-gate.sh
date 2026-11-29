# usage: sh tools/gradle-gate.sh && ./gradlew ... ; blocks until the machine has room for one more gradle job. It takes no arguments and runs nothing.
# State (lock, cap file) lives in $SF_STATE (default <temp>/shatterfish-ops), see tools/ops-env.sh.
# Wait until the machine has room for one more gradle job: fewer than $(cat $SF_STATE/gw.cap) gradle-wrapper, read on every check so the cap changes without restarting waiters (low-CPU mode, Bash 2026-11-07: CPU is capped by the 4-core pin in throttle.ps1, so 2 jobs share 4 cores; 4 rig jobs always reach 26 java: 22:14 on 2026-10-30; 4 reached 25 java and 82% on 2026-10-30 06:34 under a heavier idle baseline) processes, fewer than 16 java.exe in all,
# at least 8 GB RAM free and commit charge under 72% (idle baseline is 62-64% from non-gradle apps on 2026-10-30; three rig jobs reached 82% on 2026-10-29 21:11; watchdog trips at 85). 26+ java made explorer.exe hang on 2026-10-29; keep well under that.
# One waiter checks at a time. After the gate opens the lock is held so the caller's job shows in the next check: at most 180 s (SF_GATE_HOLD_MAX),
# but released earlier when the job has come and gone. The gate lists the PIDs of the gradle-wrapper JVMs alive at the admit (wl), then polls every 10 s (SF_GATE_HOLD_POLL);
# from 30 s on (SF_GATE_HOLD_MIN) it releases once no wrapper born after the admit is alive. A short job paid the whole 180 s before: 11 four-second test runs held the lock for about 33 minutes
# with five waiters queued and no Gradle job alive (2026-11-29). A long job stays visible and holds the lock to 180 s as before, so the pile-up of 2026-11-28 does not come back.
# A probe that prints nothing or does not start with "ok" is no answer, and no answer never releases early. A caller that starts its job later than 30 s after the admit is released early; the next waiter still checks all four limits.
# SF_GATE_STATE_CMD and SF_GATE_WRAPPERS_CMD replace the two machine probes (the four numbers, and "ok" followed by the wrapper PIDs) so tools/test-gradle-gate.sh can run on Linux without PowerShell.
# The holder touches its lock on every check, so the 5-minute rule below only removes the lock of a waiter that died. Without that, a wait longer than 5 minutes let a second and a third waiter in, and all of them started together when room appeared (two watchdog trips on 2026-11-28). tools/test-gradle-gate.sh checks it.
# SF_GATE_LOCK_POLL (seconds, 15 by default) is how often a waiter tries for the lock; the merge queue passes 1, so a merge goes ahead of measurements and tests.
# The cap is 2 when gw.cap is absent; write a number into $SF_STATE/gw.cap to change it (8 on 2026-11-12, while no one else used the machine).
# The gate only waits. A caller that passes it a command expected the gate to run it: the gate would open, exit 0 and start nothing,
# and the caller would wait on an empty log (#496). So an argument is refused before the lock is taken.
[ $# -eq 0 ] || { echo "gradle-gate.sh: takes no arguments and runs no command. Write: sh tools/gradle-gate.sh && ./gradlew ..." >&2; exit 2; }
. "$(dirname "$0")/ops-env.sh"
S=$SF_STATE
wl(){ if [ -n "$SF_GATE_WRAPPERS_CMD" ]; then sh -c "$SF_GATE_WRAPPERS_CMD"; else powershell -NoProfile -c "\$p=@(Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | Where-Object { \$_.CommandLine -match 'gradle-wrapper.jar' } | ForEach-Object { \$_.ProcessId }); 'ok ' + (\$p -join ' ')" | tr -d '\r'; fi; }
st(){ [ -n "$SF_GATE_STATE_CMD" ] && { sh -c "$SF_GATE_STATE_CMD"; return; }; powershell -NoProfile -c "\$j=@(Get-CimInstance Win32_Process -Filter \"Name='java.exe'\"); \$w=@(\$j | Where-Object { \$_.CommandLine -match 'gradle-wrapper.jar' }).Count; \$o=Get-CimInstance Win32_OperatingSystem; '{0} {1} {2} {3}' -f \$w, \$j.Count, [int](\$o.FreePhysicalMemory/1MB), [int](100*(\$o.TotalVirtualMemorySize-\$o.FreeVirtualMemory)/\$o.TotalVirtualMemorySize)" | tr -d '\r'; }
until mkdir $S/gw.lock 2>/dev/null; do
  # A lock older than 5 minutes belongs to a killed waiter.
  [ -n "$(find $S/gw.lock -maxdepth 0 -mmin +5 2>/dev/null)" ] && rmdir $S/gw.lock 2>/dev/null
  sleep ${SF_GATE_LOCK_POLL:-15}
done
while :; do set -- $(st); [ $# -eq 4 ] && [ "$1" -lt "$(cat $S/gw.cap 2>/dev/null || echo 2)" ] && [ "$2" -lt 16 ] && [ "$3" -ge 8 ] && [ "$4" -lt 72 ] && break; touch $S/gw.lock; sleep 30; done
set -- $(wl); B=" $* "
( e=$(( $(date +%s) + ${SF_GATE_HOLD_MAX:-180} )); m=$(( $(date +%s) + ${SF_GATE_HOLD_MIN:-30} ))
  while [ "$(date +%s)" -lt $e ]; do
    sleep ${SF_GATE_HOLD_POLL:-10}
    [ "$(date +%s)" -ge $m ] || continue
    case "$B" in " ok "*) ;; *) continue;; esac
    set -- $(wl); [ "$1" = ok ] || continue
    shift; n=0; for p; do case "$B" in *" $p "*) ;; *) n=1;; esac; done
    [ $n -eq 0 ] && break
  done
  rmdir $S/gw.lock 2>/dev/null ) &
