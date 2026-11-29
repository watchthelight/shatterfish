# usage: summarise-test-results.sh <label> <test-results folder>
# Prints a Markdown line for a job summary: how many top-level test classes and tests a Gradle test
# task ran, and the sum of the class times, from the JUnit XML it wrote. A nested class
# (Outer$Inner) counts with its outer class. CI appends the output to $GITHUB_STEP_SUMMARY.
label=$1; dir=$2
files=$(ls "$dir"/TEST-*.xml 2>/dev/null)
if [ -z "$files" ]; then echo "- $label: no test results in $dir"; exit 0; fi
# The <testsuite> element is the first line of a result file that holds one.
# shellcheck disable=SC2086
grep -h -m1 '<testsuite ' $files | sed -E 's/.*name="([^"]*)" tests="([0-9]+)".* time="([0-9.]+)".*/\1 \2 \3/' |
  awk -v label="$label" '{ split($1, p, "$"); seen[p[1]] = 1; tests += $2; secs += $3 }
    END { n = 0; for (k in seen) n++; printf "- %s: %d test classes, %d tests, %.0f s of test time summed over classes\n", label, n, tests, secs }'
