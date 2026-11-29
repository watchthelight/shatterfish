#!/usr/bin/env python3
"""Three-way merge of sprint-status.yaml by key.

    python tools/merge-sprint-status.py <base> <ours> <theirs> <out>
    python tools/merge-sprint-status.py --self-test

Git merges sprint-status.yaml by line, and the rows of neighbouring stories are neighbouring
lines. When main marks one story done and a branch adds or edits the row next to it, git
reports a conflict although the two sides changed different keys. The merge queue met this on
every second story of a train (2026-11-29, #488 after #480), and each one cost a push to the
branch and a full CI round for a change to no code.

This merges by key instead. `ours` is the side being merged into (main), `theirs` the branch.

- A key only one side changed takes that side's line.
- A key new in `theirs` goes after the nearest key above it in `theirs` that `ours` also has.
- A key `theirs` removed is removed when `ours` left it alone.
- `last_updated` changed on both sides keeps `ours` (tools/after-merge.py writes it again).
- Anything else is refused: a key both sides changed to different lines, a key that occurs
  twice, a key one side removed and the other changed, or a branch that edited a line that is
  not a key (a comment, a blank line). Then nothing is written and the exit status is 1, and
  the merge is a person's to make.

tools/merge-queue.sh calls it when sprint-status.yaml is the only conflicted file of a merge.
"""
import re
import subprocess
import sys
import tempfile
from pathlib import Path

KEY = re.compile(r"^(\s*)([A-Za-z0-9][A-Za-z0-9_.-]*):")


class Refused(Exception):
    pass


def key_of(line):
    """The (indent, key) a line sets, or None for a comment, a blank line or a list item."""
    if line.lstrip().startswith("#"):
        return None
    m = KEY.match(line)
    return (m.group(1), m.group(2)) if m else None


def index(lines, side):
    """Maps each key of a side to its line; a key that occurs twice is refused."""
    found = {}
    for line in lines:
        k = key_of(line)
        if k is None:
            continue
        if k in found:
            raise Refused(f"{k[1]} occurs twice in {side}")
        found[k] = line
    return found


def merge(base, ours, theirs):
    """Returns the merged text of three versions of sprint-status.yaml, or raises Refused."""
    b_lines, o_lines, t_lines = (x.splitlines(keepends=True) for x in (base, ours, theirs))
    b, o, t = index(b_lines, "base"), index(o_lines, "ours"), index(t_lines, "theirs")
    if [x for x in b_lines if key_of(x) is None] != [x for x in t_lines if key_of(x) is None]:
        raise Refused("theirs changes a line that is not a key")

    out = list(o_lines)
    held = set(o)  # the keys the result holds

    def at(k):
        return next(i for i, line in enumerate(out) if key_of(line) == k)

    above = None  # the nearest key above the current line of theirs that the result holds
    for line in t_lines:
        k = key_of(line)
        if k is None:
            continue
        in_base, in_ours = b.get(k), o.get(k)
        if line == in_base or line == in_ours:
            pass  # theirs left it alone, or both sides made the same change
        elif in_ours is None and in_base is None:
            if above is None:
                raise Refused(f"{k[1]} is new in theirs and has no key above it to follow")
            out.insert(at(above) + 1, line)
            held.add(k)
        elif in_ours is None:
            raise Refused(f"{k[1]} was removed in ours and changed in theirs")
        elif in_ours == in_base:
            out[at(k)] = line
        elif k == ("", "last_updated"):
            pass
        else:
            raise Refused(f"{k[1]} was changed on both sides")
        if k in held:
            above = k

    for k, line in b.items():
        if k in t:
            continue
        if k not in o:
            continue
        if o[k] != line:
            raise Refused(f"{k[1]} was removed in theirs and changed in ours")
        del out[at(k)]

    index(out, "the result")
    return "".join(out)


def read(path):
    """The text of a file with its line endings as they are."""
    with open(path, encoding="utf-8", newline="") as f:
        return f.read()


def write(path, text):
    with open(path, "w", encoding="utf-8", newline="") as f:
        f.write(text)


def git_conflicts(base, ours, theirs):
    """True when git's own line merge of the three texts reports a conflict."""
    with tempfile.TemporaryDirectory() as d:
        paths = []
        for name, text in (("ours", ours), ("base", base), ("theirs", theirs)):
            write(Path(d) / name, text)
            paths.append(str(Path(d) / name))
        # git merge-file exits with the number of conflicts, and with 255 when it could not run.
        return 0 < subprocess.run(["git", "merge-file", "-p", *paths], capture_output=True).returncode < 128


def refused(base, ours, theirs):
    try:
        merge(base, ours, theirs)
    except Refused as e:
        return str(e)
    return None


def self_test():
    head = "# a comment\nlast_updated: 2026-11-28\ndevelopment_status:\n"
    base = head + "  10-47-a: done  # one\n  10-51-b: review  # two\n  10-49-c: done\n"

    # The case of 2026-11-29: main marks 10-51 done, the branch adds 10-50 on the line above it.
    ours = base.replace("10-51-b: review", "10-51-b: done").replace("2026-11-28", "2026-11-29")
    theirs = base.replace("  10-51-b", "  10-50-d: review  # new\n  10-51-b")
    want = head.replace("2026-11-28", "2026-11-29") + (
        "  10-47-a: done  # one\n  10-50-d: review  # new\n  10-51-b: done  # two\n  10-49-c: done\n")
    assert merge(base, ours, theirs) == want, merge(base, ours, theirs)
    # The control: this is a case git's line merge cannot do, so the assertion above says something.
    assert git_conflicts(base, ours, theirs), "git merged the planted case by line"

    # Two neighbouring rows, one changed on each side.
    theirs = base.replace("10-49-c: done", "10-49-c: review  # mine")
    got = merge(base, ours, theirs)
    assert "  10-51-b: done  # two\n  10-49-c: review  # mine\n" in got, got
    assert git_conflicts(base, ours, theirs)

    # Two new rows in a row keep their order, and a row new at the end lands at the end.
    theirs = base.replace("  10-51-b", "  10-50-d: review\n  10-53-e: review\n  10-51-b") + "  10-54-f: backlog\n"
    got = merge(base, ours, theirs)
    assert "  10-47-a: done  # one\n  10-50-d: review\n  10-53-e: review\n  10-51-b: done  # two\n" in got, got
    assert got.endswith("  10-49-c: done\n  10-54-f: backlog\n"), got

    # The same change on both sides is no conflict; last_updated on both sides keeps ours.
    theirs = ours.replace("2026-11-29", "2026-11-27")
    assert merge(base, ours, theirs) == ours

    # A row the branch removed goes when main left it alone.
    assert "10-49-c" not in merge(base, ours, base.replace("  10-49-c: done\n", ""))

    # Refusals: these stay a person's merge.
    said = refused(base, ours, base.replace("10-51-b: review", "10-51-b: in-progress"))
    assert said == "10-51-b was changed on both sides", said
    said = refused(base, ours, base.replace("# a comment", "# another comment"))
    assert said == "theirs changes a line that is not a key", said
    said = refused(base, ours, base.replace("  10-51-b: review  # two\n", ""))
    assert said == "10-51-b was removed in theirs and changed in ours", said
    said = refused(base, base.replace("  10-49-c: done\n", ""), base.replace("10-49-c: done", "10-49-c: review"))
    assert said == "10-49-c was removed in ours and changed in theirs", said
    said = refused(base, ours, base + "  10-47-a: done  # one\n")
    assert said == "10-47-a occurs twice in theirs", said
    # A prefix of a key is another key.
    got = merge(base, ours, base + "  10-5: backlog\n")
    assert got.endswith("  10-49-c: done\n  10-5: backlog\n"), got
    print("merge-sprint-status: self-test passed")


def main(argv):
    if argv == ["--self-test"]:
        self_test()
        return 0
    if len(argv) != 4:
        print(__doc__.strip().split("\n\n")[1], file=sys.stderr)
        return 2
    base, ours, theirs = (read(p) for p in argv[:3])
    try:
        merged = merge(base, ours, theirs)
    except Refused as e:
        print(f"merge-sprint-status: refused: {e}", file=sys.stderr)
        return 1
    write(argv[3], merged)
    print("merge-sprint-status: merged by key")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
