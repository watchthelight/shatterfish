#!/usr/bin/env python3
"""Three-way merge of sprint-status.yaml by key.

    python tools/merge-sprint-status.py <base> <ours> <theirs> <out>
    python tools/merge-sprint-status.py --git <ours-rev> <theirs-rev> <path> <out>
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

With --git the three texts are read from the repository in the current directory, and the base
is worked out here instead of taken from git. That matters for a stacked train. A story branch
that merged the branch ahead of it and main has two merge bases with main once that branch is
merged: the head of the branch ahead and the main it merged. Git makes its base by merging
those two by line, which conflicts in the same rows, so the base it hands out (index stage 1)
holds conflict markers and no merge by key can be made from it. Here the two bases are merged
by key, on their own base, and the result is the base (2026-11-29, story 10.53 behind #488).
More than two merge bases are refused.

tools/merge-queue.sh calls it with --git when sprint-status.yaml is the only conflicted file
of a merge.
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


def git(*args, cwd=None):
    """The output of a git command, with its line endings as they are; a command that fails is refused."""
    done = subprocess.run(["git", *args], capture_output=True, cwd=cwd)
    if done.returncode != 0:
        said = done.stderr.decode("utf-8", "replace").strip()
        raise Refused(f"git {' '.join(args)} failed: {said}")
    return done.stdout.decode("utf-8")


def base_text(ours, theirs, path, cwd=None, depth=0):
    """Returns (text, bases): the text of path at the merge base of two commits, and the base commits.

    One merge base gives its text. Two give their own merge by key, on their own base, found the
    same way. Git merges them by line instead and leaves conflict markers in the base it hands out.
    """
    bases = git("merge-base", "--all", ours, theirs, cwd=cwd).split()
    if len(bases) == 1:
        return git("show", f"{bases[0]}:{path}", cwd=cwd), bases
    if len(bases) != 2:
        raise Refused(f"{ours} and {theirs} have {len(bases)} merge bases")
    if depth == 3:
        raise Refused("the merge bases have two merge bases of their own, four levels deep")
    first, second = bases
    below, _ = base_text(first, second, path, cwd, depth + 1)
    return merge(below, git("show", f"{first}:{path}", cwd=cwd), git("show", f"{second}:{path}", cwd=cwd)), bases


def merge_revs(ours, theirs, path, cwd=None):
    """Returns (text, bases): path merged by key between two commits of the repository in cwd."""
    base, bases = base_text(ours, theirs, path, cwd)
    return merge(base, git("show", f"{ours}:{path}", cwd=cwd), git("show", f"{theirs}:{path}", cwd=cwd)), bases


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

    with tempfile.TemporaryDirectory() as d:
        self_test_stacked(d, base)
    print("merge-sprint-status: self-test passed")


def self_test_stacked(d, base):
    """The case of story 10.53 behind #488, in a repository made for it: a stacked branch and two merge bases."""
    name = "s.yaml"
    me = ("-c", "user.name=self-test", "-c", "user.email=self-test@example.invalid",
          "-c", "core.autocrlf=false", "-c", "commit.gpgsign=false")

    def g(*args):
        return git(*me, *args, cwd=d).strip()

    def commit(text, message):
        write(Path(d) / name, text)
        g("add", name)
        g("commit", "-q", "-m", message)
        return g("rev-parse", "HEAD")

    def merge_commit(text, second, message):
        """A merge of `second` into the branch checked out, with `text` as the file: no git merge is run."""
        write(Path(d) / name, text)
        g("add", name)
        made = g("commit-tree", g("write-tree"), "-p", g("rev-parse", "HEAD"), "-p", second, "-m", message)
        g("reset", "-q", "--hard", made)
        return made

    g("init", "-q", "-b", "main")
    main_0 = commit(base, "the train starts")
    # Story a adds its row above 10-51; main marks 10-51 done (the bookkeeping of the story before).
    a_text = base.replace("  10-51-b", "  10-50-d: review  # a\n  10-51-b")
    done_51 = base.replace("10-51-b: review", "10-51-b: done")
    g("checkout", "-q", "-b", "a")
    a = commit(a_text, "story a")
    g("checkout", "-q", "main")
    main_1 = commit(done_51, "bookkeeping")
    # Story b is stacked on a: it adds its row, then merges main, as a branch does before its push.
    g("checkout", "-q", "-b", "b", a)
    commit(a_text + "  10-53-e: review  # b\n", "story b")
    stacked = merge(base, done_51, a_text) + "  10-53-e: review  # b\n"
    b = merge_commit(stacked, main_1, "merge main into b")
    # Main merges a, then its bookkeeping marks 10-50 done.
    g("checkout", "-q", "main")
    merge_commit(merge(base, done_51, a_text), a, "merge a")
    main_2 = commit(merge(base, done_51, a_text).replace("10-50-d: review", "10-50-d: done"), "bookkeeping a")

    text, bases = base_text(main_1, a, name, cwd=d)
    assert (text, bases) == (base, [main_0]), (text, bases)
    assert sorted(g("merge-base", "--all", main_2, b).split()) == sorted([main_1, a]), "the planted train has one merge base"

    # The controls. Git cannot make this merge, and the base it hands out cannot be merged by key either.
    tried = subprocess.run(["git", *me, "merge", "-q", "--no-commit", b], capture_output=True, cwd=d)
    assert tried.returncode != 0, "git merged the stacked branch by line"
    stage_1 = git("show", f":1:{name}", cwd=d)
    assert "<<<<<<<" in stage_1, stage_1
    assert refused(stage_1, git("show", f":2:{name}", cwd=d), git("show", f":3:{name}", cwd=d)), "stage 1 merged by key"
    g("merge", "--abort")

    got, bases = merge_revs(main_2, b, name, cwd=d)
    want = git("show", f"{main_2}:{name}", cwd=d) + "  10-53-e: review  # b\n"
    assert got == want, got
    assert "  10-50-d: done  # a\n  10-51-b: done  # two\n" in got, got
    assert sorted(bases) == sorted([main_1, a]), bases

    # A key the two merge bases disagree on is refused, as it is between two sides.
    g("checkout", "-q", "-b", "a2", main_0)
    a2 = commit(base.replace("10-51-b: review", "10-51-b: in-progress"), "story a2 edits the row main edits")
    g("checkout", "-q", "-b", "b2")
    b2 = merge_commit(done_51, main_1, "merge main into b2")
    g("checkout", "-q", "-b", "main2", main_1)
    main2 = merge_commit(done_51, a2, "merge a2")
    try:
        merge_revs(main2, b2, name, cwd=d)
    except Refused as e:
        assert str(e) == "10-51-b was changed on both sides", str(e)
    else:
        raise AssertionError("two merge bases that disagree were merged")


def main(argv):
    if argv == ["--self-test"]:
        self_test()
        return 0
    try:
        if len(argv) == 5 and argv[0] == "--git":
            merged, bases = merge_revs(argv[1], argv[2], argv[3])
            said = "merged by key on " + " and ".join(x[:9] for x in bases)
        elif len(argv) == 4:
            merged = merge(*(read(p) for p in argv[:3]))
            said = "merged by key"
        else:
            print(__doc__.strip().split("\n\n")[1], file=sys.stderr)
            return 2
    except Refused as e:
        print(f"merge-sprint-status: refused: {e}", file=sys.stderr)
        return 1
    write(argv[-1], merged)
    print(f"merge-sprint-status: {said}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
