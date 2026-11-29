"""MkDocs hook: build the registers that only repeat what the code or a folder already says.

Three lists used to be typed and kept in step by hand, and every pull request that added a story's
worth of content edited the same lines (issue #489):

* the counts line of the heuristics table on ``brain-rules.md``, built here from the table's own rows
  (``HeuristicLinkTest`` holds those rows against the code);
* the Rows column of ``rules/index.md``, built here from the page each entry links
  (``RulesIndexCountTest`` holds that the cell is the placeholder, never a typed number);
* the dated pages of ``results/index.md`` that its curated table does not link, built here from the
  folder, as ``ideas_index.py`` does for ideas (``BuiltRegistersTest`` holds the wiring).

Writing them at build time means no committed copy can drift and no two pull requests edit a common line.
"""

from __future__ import annotations

import re
from pathlib import Path

HEURISTICS_MARKER = "<!-- heuristics-summary -->"
HEURISTICS_BEGIN = "<!-- heuristics:begin"
HEURISTICS_END = "<!-- heuristics:end -->"

ROWS_PLACEHOLDER = "<!-- rows -->"
RULES_ENTRY = re.compile(r"^(\| \[[^\]]+\]\(([a-z-]+\.md)\) \| )<!-- rows -->( \|.*)$")

RESULTS_MARKER = "<!-- results-list -->"
RESULTS_NAME = re.compile(r"^(\d{4}-\d{2}-\d{2})-[A-Za-z0-9]+(?:[-.][A-Za-z0-9]+)*\.md$")
MARKDOWN_LINK = re.compile(r"\]\(([^)#\s]+\.md)(?:#[^)]*)?\)")


def heuristics_summary(markdown: str) -> str:
    """The counts line, from the rows between the heuristics markers of the page."""
    begin = markdown.find(HEURISTICS_BEGIN)
    end = markdown.find(HEURISTICS_END)
    if begin < 0 or end < begin:
        raise ValueError("brain-rules.md has no heuristics:begin and heuristics:end markers, so the counts cannot be built")
    found = rule = lore = measured = unlinked = 0
    for line in markdown[begin:end].splitlines():
        cells = [cell.strip() for cell in line.strip().strip("|").split("|")]
        if len(cells) < 5 or not cells[0].startswith("`") or cells[0].startswith("`-"):
            continue
        found += 1
        linked = cells[2]
        if linked.startswith("unlinked"):
            unlinked += 1
        elif linked.startswith("Rule ["):
            rule += 1
        elif linked.startswith("Lore `"):
            lore += 1
        else:
            measured += 1
    if found == 0 or found != rule + lore + measured + unlinked:
        raise ValueError(f"the heuristics table has {found} rows and the categories add up to {rule + lore + measured + unlinked}")
    return (
        f"Heuristics found: {found}. Linked to a Rule: {rule}. Linked to a Lore claim: {lore}. "
        f"Linked to a measurement (Tier 3 unless the row says 2): {measured}. Unlinked: {unlinked}."
    )


def rules_rows(page: Path) -> int:
    """A Rules page's rule rows: table lines, less the header (the rule under it starts with ``|-``)."""
    lines = 0
    for line in page.read_text(encoding="utf-8").splitlines():
        if line.startswith("| "):
            lines += 1
    return lines - 1


def rules_index(markdown: str, folder: Path) -> str:
    out = []
    for line in markdown.splitlines():
        match = RULES_ENTRY.match(line)
        if match:
            line = f"{match.group(1)}{rules_rows(folder / match.group(2))}{match.group(3)}"
        out.append(line)
    return "\n".join(out)


def results_list(markdown: str, folder: Path) -> str:
    """One bullet per dated results page that the curated table does not link, newest first."""
    linked = set(MARKDOWN_LINK.findall(markdown))
    items = []
    for path in sorted(folder.glob("*.md"), reverse=True):
        match = RESULTS_NAME.match(path.name)
        if not match or path.name in linked:
            continue
        title = path.stem
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.startswith("# "):
                title = line[2:].strip()
                break
        items.append(f"- {match.group(1)}: [{title}]({path.name})")
    return "\n".join(items) if items else "No dated page is missing from the table above."


def on_page_markdown(markdown, page, config, files):
    name = page.file.src_uri.replace("\\", "/")
    docs = Path(config["docs_dir"])
    if name == "brain-rules.md":
        if HEURISTICS_MARKER not in markdown:
            raise ValueError("brain-rules.md has no " + HEURISTICS_MARKER + " marker")
        return markdown.replace(HEURISTICS_MARKER, heuristics_summary(markdown))
    if name == "rules/index.md":
        return rules_index(markdown, docs / "rules")
    if name == "results/index.md":
        if RESULTS_MARKER not in markdown:
            raise ValueError("results/index.md has no " + RESULTS_MARKER + " marker")
        return markdown.replace(RESULTS_MARKER, results_list(markdown, docs / "results"))
    return markdown
