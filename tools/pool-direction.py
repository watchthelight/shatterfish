#!/usr/bin/env python3
"""Pool the per-class tables of several :rig:direction folders into one table.

    python tools/pool-direction.py <folder> [<folder> ...]
    python tools/pool-direction.py --self-test

Each folder holds a direction.md. Rows of the form `n/m | n/m` (and the Runs row) are summed
over the folders for each class; the pooled block is recomputed from the classes, not copied.

Two more things are pooled, because the fight is on depths 6 to 10 and the class rows stop at
depth 5:

- The `deaths by depth 1..N` row is summed depth by depth, and N is the deepest any of the
  tables shows. The table files a death under the deepest floor its Run reached, which is not
  always the floor it died on (`RunLoop.java:790`; issue #503). So the columns from depth N
  down, summed, are the Runs that died after reaching depth N. A Run that ended without a
  death is in no column, so this is not quite "reached depth N".
- A row of the form `n/m | n/m` that a table prints only in its own pooled block (`reach depth
  4` and `reach depth 6` today) is summed over the folders and printed in the pooled block.
  There is no such figure per class to print.

Rows that are means or medians are not pooled (they do not add up) and are left out. A class
heading comes twice in a direction.md, first over the class's rows and then over its killers
table; only the first is read.

A folder that lacks a row the other folders have (the deaths row of a class, or a row of the
pooled block) is an error: the sum would be short and nothing in the table would say so.
"""
import re
import sys
import tempfile
from pathlib import Path

ORDER = ["WARRIOR", "MAGE", "ROGUE", "HUNTRESS", "DUELIST", "CLERIC"]
FRACTION = re.compile(r"\| ([^|]+?) \| (\d+)/(\d+) \| (\d+)/(\d+) \|")
RUNS = re.compile(r"\| Runs \| (\d+) \| (\d+) \|")
# Matched before FRACTION: with N = 2 the deaths row has the shape of a fraction row.
DEATHS = re.compile(r"\| deaths by depth 1\.\.\d+ \| ([\d/]+|none) \| ([\d/]+|none) \|")
DEATHS_ROW = "deaths by depth"


def counts(cell):
    return [] if cell == "none" else [int(n) for n in cell.split("/")]


def add(a, b):
    """Two lists of deaths per depth, summed; the shorter one has no deaths further down."""
    n = max(len(a), len(b))
    a, b = a + [0] * (n - len(a)), b + [0] * (n - len(b))
    return [x + y for x, y in zip(a, b)]


def short(what, folders):
    raise SystemExit(f"pool-direction: no '{what}' in {', '.join(folders)}; the pooled row would be short")


def pool(folders):
    """Returns the fraction rows {(class, row): [base_n, base_m, cur_n, cur_m]}, their keys in
    first-seen order, the deaths rows {class: (base per depth, current per depth)} and the rows
    only the tables' own pooled blocks carry {row: [base_n, base_m, cur_n, cur_m]}."""
    rows = {}
    order = []
    deaths = {}
    with_deaths = {}
    of_pooled = {}
    with_pooled = {}
    classes_of = {}
    for folder in folders:
        cls = None
        read = set()
        for line in (Path(folder) / "direction.md").read_text(encoding="utf-8").splitlines():
            m = re.match(r"#### (\w+)", line)
            if m:
                cls = None if m.group(1) in read else m.group(1)
                read.add(m.group(1))
                continue
            if cls is None:
                continue
            m = DEATHS.match(line)
            if m:
                if cls != "pooled":
                    base, cur = deaths.get(cls, ([], []))
                    deaths[cls] = (add(base, counts(m.group(1))), add(cur, counts(m.group(2))))
                    with_deaths.setdefault(cls, []).append(str(folder))
                continue
            if cls == "pooled":
                m = FRACTION.match(line)
                if m:
                    vals = [int(m.group(i)) for i in (2, 3, 4, 5)]
                    of_pooled[m.group(1)] = [a + b for a, b in zip(of_pooled.get(m.group(1), [0] * 4), vals)]
                    with_pooled.setdefault(m.group(1), []).append(str(folder))
                continue
            m = RUNS.match(line)
            if m:
                key, vals = (cls, "Runs"), [int(m.group(1)), 0, int(m.group(2)), 0]
            else:
                m = FRACTION.match(line)
                if not m:
                    continue
                key, vals = (cls, m.group(1)), [int(m.group(i)) for i in (2, 3, 4, 5)]
            if key not in rows:
                rows[key] = [0, 0, 0, 0]
                order.append(key)
            rows[key] = [a + b for a, b in zip(rows[key], vals)]
        for name in read - {"pooled"}:
            classes_of.setdefault(name, []).append(str(folder))
    for cls, having in with_deaths.items():
        lacking = [f for f in classes_of[cls] if f not in having]
        if lacking:
            short(f"{DEATHS_ROW} row for {cls}", lacking)
    by_class = {name for _, name in rows}
    only_pooled = {name: v for name, v in of_pooled.items() if name not in by_class}
    for name in only_pooled:
        lacking = [str(f) for f in folders if str(f) not in with_pooled[name]]
        if lacking:
            short(f"{name} row in the pooled block", lacking)
    return rows, order, deaths, only_pooled


def deaths_line(base, cur):
    n = max(len(base), len(cur))
    if n == 0:
        return f"| {DEATHS_ROW} 1..0 | none | none |  |"
    base, cur = add(base, [0] * n), add(cur, [0] * n)
    return f"| {DEATHS_ROW} 1..{n} | {'/'.join(map(str, base))} | {'/'.join(map(str, cur))} |  |"


def fraction_line(name, v):
    return f"| {name} | {v[0]}/{v[1]} | {v[2]}/{v[3]} | {v[2] - v[0]:+d} |"


def render(rows, order, deaths, only_pooled):
    names = []
    for _, name in order:
        if name not in names:
            names.append(name)
    classes = [c for c in ORDER if any(k[0] == c for k in rows)]
    classes += sorted({k[0] for k in rows} - set(classes))
    out = []
    for cls in classes + ["pooled"]:
        out += [f"#### {cls}", "", "| | base | current | delta |", "|---|---|---|---|"]
        for name in names:
            if cls == "pooled":
                parts = [rows[(c, name)] for c in classes if (c, name) in rows]
                v = [sum(p[i] for p in parts) for i in range(4)] if parts else None
            else:
                v = rows.get((cls, name))
            if v is None:
                continue
            if name == "Runs":
                out.append(f"| Runs | {v[0]} | {v[2]} | {v[2] - v[0]:+d} |")
            else:
                out.append(fraction_line(name, v))
        if cls == "pooled":
            out += [fraction_line(name, v) for name, v in only_pooled.items()]
            base, cur = [], []
            for c in classes:
                if c in deaths:
                    base, cur = add(base, deaths[c][0]), add(cur, deaths[c][1])
            if any(c in deaths for c in classes):
                out.append(deaths_line(base, cur))
        elif cls in deaths:
            out.append(deaths_line(*deaths[cls]))
        out.append("")
    return "\n".join(out)


def table(blocks, pooled):
    """A direction.md for the self-test, in the shape :rig:direction writes: a block per class
    {class: (runs, reach 5 base, reach 5 current, deaths row or None)}, the table's own pooled
    block with the given lines, then the killers tables under the same headings."""
    out = ["### Direction", ""]
    for cls, (runs, base, cur, deaths) in blocks.items():
        out += [f"#### {cls}", "", "| | abc | current def | delta |", "|---|---|---|---|",
                f"| Runs | {runs} | {runs} | 0 |",
                f"| reach depth 5 | {base}/{runs} | {cur}/{runs} | {cur - base:+d} |",
                "| median turns | 2374.0 | 2387.0 | +13 |"]
        if deaths:
            out.append(deaths)
        out += ["| searches per floor | 11.84 | 12.07 | +0.24 |", ""]
    out += ["#### pooled", "", "| | abc | current def | delta |", "|---|---|---|---|",
            # Planted wrong on purpose: the pooled block is recomputed from the classes, never copied.
            "| Runs | 99 | 99 | 0 |", "| reach depth 5 | 99/99 | 99/99 | 0 |",
            "| deaths by depth 1..2 | 9/9 | 9/9 |  |"] + pooled + [""]
    out += ["Deaths by depth, top killers:", ""]
    for cls in list(blocks) + ["pooled"]:
        out += [f"#### {cls}", "", "| depth | deaths | top killers |", "|---|---|---|",
                "| 2 | 2 | Snake 2 |", "| reach depth 5 | 7/7 | 7/7 | 0 |", ""]
    return "\n".join(out)


def self_test():
    """Planted tables. The deaths row is summed per depth and padded; a deaths row of two depths
    is not taken for a fraction; a row of the pooled block alone is summed; the second block
    under a class heading is not read; the pooled block's own figures are not copied; a folder
    without a row the others have is refused."""
    with tempfile.TemporaryDirectory() as tmp:
        one, two, bare, thin = (Path(tmp) / n for n in ("one", "two", "bare", "thin"))
        for folder in (one, two, bare, thin):
            folder.mkdir()
        (one / "direction.md").write_text(table({
            "WARRIOR": (4, 3, 3, "| deaths by depth 1..3 | 1/0/3 | 1/1/2 |  |"),
            "MAGE": (4, 2, 3, "| deaths by depth 1..2 | 3/1 | 2/2 |  |"),
        }, ["| reach depth 6 | 1/8 | 2/8 | +1 |"]), encoding="utf-8")
        (two / "direction.md").write_text(table({
            "WARRIOR": (4, 2, 4, "| deaths by depth 1..5 | 0/2/0/1/1 | 0/0/0/0/4 |  |"),
            "MAGE": (4, 4, 4, "| deaths by depth 1..0 | none | none |  |"),
        }, ["| reach depth 6 | 3/8 | 5/8 | +2 |"]), encoding="utf-8")
        (bare / "direction.md").write_text(table({
            "WARRIOR": (4, 2, 4, None),
            "MAGE": (4, 4, 4, "| deaths by depth 1..1 | 4 | 4 |  |"),
        }, ["| reach depth 6 | 3/8 | 5/8 | +2 |"]), encoding="utf-8")
        (thin / "direction.md").write_text(table({
            "WARRIOR": (4, 2, 4, "| deaths by depth 1..1 | 4 | 4 |  |"),
            "MAGE": (4, 4, 4, "| deaths by depth 1..1 | 4 | 4 |  |"),
        }, []), encoding="utf-8")
        got = render(*pool([one, two])).splitlines()
        want = [
            "| deaths by depth 1..5 | 1/2/3/1/1 | 1/1/2/0/4 |  |",   # WARRIOR, padded to the deeper table
            "| deaths by depth 1..2 | 3/1 | 2/2 |  |",               # MAGE, and "none" adds nothing
            "| deaths by depth 1..5 | 4/3/3/1/1 | 3/3/2/0/4 |  |",   # pooled over both classes
            "| reach depth 5 | 5/8 | 7/8 | +2 |",                    # WARRIOR
            "| reach depth 5 | 6/8 | 7/8 | +1 |",                    # MAGE
            "| reach depth 5 | 11/16 | 14/16 | +3 |",                # pooled, from the classes
            "| reach depth 6 | 4/16 | 7/16 | +3 |",                  # the pooled blocks' own row
            "| Runs | 16 | 16 | +0 |",
        ]
        problems = [f"not printed: {line}" for line in want if line not in got]
        for row, times in (("| deaths by depth", 3), ("| reach depth 5", 3), ("| reach depth 6", 1), ("| Runs", 3)):
            n = sum(line.startswith(row) for line in got)
            if n != times:
                problems.append(f"{row} printed {n} times, not {times}")
        for folders, word in (([one, bare], "WARRIOR"), ([one, thin], "reach depth 6")):
            try:
                pool(folders)
            except SystemExit as refused:
                if word not in str(refused) or folders[1].name not in str(refused):
                    problems.append(f"the refusal names neither {word} nor the folder: {refused}")
            else:
                problems.append(f"a folder without the {word} row was pooled")
        if problems:
            sys.exit("pool-direction: self-test FAILED\n  " + "\n  ".join(problems) + "\ngot:\n  " + "\n  ".join(got))
    print("pool-direction: self-test passed")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    sys.stdout.reconfigure(encoding="utf-8")
    if sys.argv[1] == "--self-test":
        self_test()
    else:
        print(render(*pool(sys.argv[1:])))
