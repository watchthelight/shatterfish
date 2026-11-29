# usage: check-rig-shards.sh <N>
# Proves that the N rig test shards (-Pshatterfish.shard=K/N, ADR-0027) partition the rig tests:
# every top-level test class that the unsharded :rig:test selects is selected by exactly one
# shard, and no shard selects anything else. It uses Gradle's --test-dry-run, which selects tests
# without running them. Prints a Markdown table; exits 1 on any difference. Run from the repository
# root (GRADLE_ARGS adds Gradle options, as CI needs), behind tools/gradle-gate.sh on a shared machine. CI runs it in the shortest job.
N=${1:?usage: check-rig-shards.sh <N>}
res=shatterfish/rig/build/test-results/test
work=$(mktemp -d) || exit 1

# One line per top-level class that has a result file, nested classes folded into their outer class.
classes() { ls "$res"/TEST-*.xml 2>/dev/null | sed -E 's|.*/TEST-||; s|\.xml$||; s|\$.*||' | sort -u; }
count_tests() { grep -h -m1 '<testsuite ' "$res"/TEST-*.xml | sed -E 's/.*tests="([0-9]+)".*/\1/' | awk '{ n += $1 } END { print n + 0 }'; }

# run <name> [gradle args]: a dry run, then the classes and test count it selected. The test task
# rewrites its result folder on every run (--rerun keeps a cached result from standing in).
run() {
  p=$1; shift
  ./gradlew :rig:test --test-dry-run --rerun --console=plain -q $GRADLE_ARGS "$@" >&2 || { echo "dry run failed: $*" >&2; exit 1; }
  classes > "$work/$p.classes"; count_tests > "$work/$p.tests"
}

run all
all_classes=$(wc -l < "$work/all.classes"); all_tests=$(cat "$work/all.tests")
if [ "$all_classes" -eq 0 ]; then echo "The unsharded dry run selected no test class." >&2; exit 1; fi

echo "| selection | test classes | tests |"
echo "|---|---|---|"
echo "| unsharded | $all_classes | $all_tests |"
k=1; sum_classes=0; sum_tests=0; : > "$work/union"
while [ "$k" -le "$N" ]; do
  run "s$k" "-Pshatterfish.shard=$k/$N"
  c=$(wc -l < "$work/s$k.classes"); t=$(cat "$work/s$k.tests")
  echo "| shard $k/$N | $c | $t |"
  sum_classes=$((sum_classes + c)); sum_tests=$((sum_tests + t))
  cat "$work/s$k.classes" >> "$work/union"
  k=$((k + 1))
done
echo "| shards together | $sum_classes | $sum_tests |"
echo

sort "$work/union" > "$work/union.sorted"
dups=$(uniq -d "$work/union.sorted")
missing=$(comm -23 "$work/all.classes" "$work/union.sorted")
extra=$(comm -13 "$work/all.classes" "$work/union.sorted")
if [ -n "$dups" ] || [ -n "$missing" ] || [ -n "$extra" ] || [ "$sum_tests" -ne "$all_tests" ]; then
  echo "The shards do not partition the rig tests."
  [ -n "$dups" ] && printf 'In more than one shard:\n%s\n' "$dups"
  [ -n "$missing" ] && printf 'In no shard:\n%s\n' "$missing"
  [ -n "$extra" ] && printf 'In a shard but not in the unsharded run:\n%s\n' "$extra"
  exit 1
fi
echo "Partition holds: every one of the $all_classes test classes runs in exactly one of the $N shards."
