"""Write one row per paired Run of a tools/measure.sh measurement: the baseline and the candidate side by side.

usage: python -I extract-pairs.py <measure folder> <out.tsv> "<what was measured>" [slice ...]

The measure folder holds one folder per salt base (1000 and 3000 unless named), each with a baseline/ and a
current/ folder of Run logs as :rig:direction writes them. A file name that is in both is one pair: the same
seed, class and salt, played by the baseline and by the candidate. Read per Run:

- the first line of the Run log (the header: class, seed code, salt, commit),
- its last line (the end record: cause, win, score, depth, turns, bosses),
- the ending file beside it (boss_kills),
- the arrivals table beside it (the deepest depth of any row).

The Run logs are too large to commit (about 3 GB a measurement), so the two .tsv files in this folder are
what ADR-0028 and KeepRuleTest read. Lines that start with # say where a file came from.
"""
import json
import os
import sys

CLASSES = ["WARRIOR", "MAGE", "ROGUE", "HUNTRESS", "DUELIST", "CLERIC"]

COLUMNS = ["cause", "win", "score", "depth", "deepest", "turns", "bosses", "kills"]


def first_line(path):
    with open(path, "rb") as f:
        return f.readline().decode("utf-8")


def last_line(path):
    with open(path, "rb") as f:
        f.seek(0, os.SEEK_END)
        size = f.tell()
        block = min(size, 8192)
        f.seek(size - block)
        data = f.read(block)
    return [line for line in data.split(b"\n") if line.strip()][-1].decode("utf-8")


def side(folder):
    runs = {}
    for name in sorted(os.listdir(folder)):
        if not name.endswith(".jsonl") or name == "runs.jsonl":
            continue
        path = os.path.join(folder, name)
        header = json.loads(first_line(path))
        if header.get("t") != "header":
            raise SystemExit("no header in " + path)
        end = json.loads(last_line(path))
        if end.get("t") != "end":
            raise SystemExit("no end record in " + path)
        with open(path[: -len(".jsonl")] + ".ending.json", encoding="utf-8") as f:
            ending = json.load(f)
        arrivals = os.path.join(folder, "%s-%s-%s.arrivals.tsv" % (header["class"], header["seedcode"], header["salt"]))
        deepest = 0
        with open(arrivals, encoding="utf-8") as f:
            for line in f.read().splitlines()[1:]:
                if line.strip():
                    deepest = max(deepest, int(line.split("\t")[0]))
        runs[name] = (header, end["outcome"], ending, deepest)
    return runs


def cells(outcome, ending, deepest):
    kills = ending.get("boss_kills") or []
    return [outcome["cause"], "1" if outcome["win"] else "0", str(outcome["score"]), str(outcome["depth"]), str(deepest),
            str(outcome["turns"]), str(outcome["bosses"]), ",".join(kills) if kills else "-"]


def main():
    root, out, what = sys.argv[1], sys.argv[2], sys.argv[3]
    slices = sys.argv[4:] or ["1000", "3000"]
    rows = []
    commits = set()
    for s in slices:
        base = side(os.path.join(root, s, "baseline"))
        cur = side(os.path.join(root, s, "current"))
        if set(base) != set(cur):
            raise SystemExit("unpaired files in " + s)
        for name in base:
            hb, ob, eb, db = base[name]
            hc, oc, ec, dc = cur[name]
            if (hb["class"], hb["salt"], hb["seedcode"]) != (hc["class"], hc["salt"], hc["seedcode"]):
                raise SystemExit("not a pair: " + name)
            commits.add((hb["commit"], hc["commit"]))
            rows.append([s, hb["class"], str(int(hb["salt"], 16)), hb["seedcode"]] + cells(ob, eb, db) + cells(oc, ec, dc))
    if len(commits) != 1:
        raise SystemExit("more than one pair of commits: %s" % sorted(commits))
    baseline, candidate = commits.pop()
    rows.sort(key=lambda r: (int(r[0]), CLASSES.index(r[1]), int(r[2])))
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write("# %s\n" % what)
        f.write("# One row per pair: the same seed, class and salt played by the baseline (b_) and by the candidate (c_).\n")
        f.write("# standard set, all six classes, the first 40 of each, salt bases %s; %d pairs.\n" % (" and ".join(slices), len(rows)))
        f.write("# baseline commit %s, candidate commit %s (from the Run log headers).\n" % (baseline, candidate))
        f.write("# depth: the end record's depth. deepest: the deepest depth in the Run's arrivals table. kills: the ending file's boss_kills.\n")
        f.write("# Written by extract-pairs.py beside this file from Run logs that are too large to commit.\n")
        f.write("\t".join(["slice", "class", "salt", "seedcode"] + ["b_" + c for c in COLUMNS] + ["c_" + c for c in COLUMNS]) + "\n")
        for r in rows:
            f.write("\t".join(r) + "\n")
    print(len(rows), "pairs, baseline", baseline, "candidate", candidate)


main()
