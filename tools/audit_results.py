"""Audit results as data: make a run, and compare one run with another.

    python tools/audit_results.py extract docs/audit/2026-12-22     findings, as JSON
    python tools/audit_results.py measure                           sizes, as JSON
    python tools/audit_results.py compare baseline after-sample     what changed

A run is one file in `docs/audit/runs/`. The reports are written for a person to
read; this is the half that can be lined up against the next audit, which is the
only way "leaner" and "fewer bugs" stop being opinions.

A finding keeps its id for good. A later run says what became of it: `open`,
`fixed`, or `unchecked`, which is not the same as fixed and is never counted as
fixed.
"""

from __future__ import annotations

import gzip
import json
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RUNS = os.path.join(ROOT, "docs", "audit", "runs")
SEVERITIES = ("critical", "high", "medium", "low")
AREAS = {"ND": "First use, desktop", "NP": "First use, phone",
         "LB": "Links: browsing", "LT": "Links: tools",
         "OD": "Organize and Develop", "MD": "Metadata",
         "RM": "Review and Maintain", "PL": "Server and settings"}

# A second audit of the same areas puts its number in the middle: L2B4 is LB.
_ID = re.compile(r"^(?:#+ |- |\| )?(?:\*\*)?((?:%s)\d+)\b(.*)$"
                 % "|".join(f"{a[0]}\\d?{a[1]}" for a in AREAS))
_SEVERITY = re.compile(r"^\W*(critical|high|medium|low)\b(?: \([^)]*\)| on a NAS)?\W*", re.I)


def _short(text: str) -> str:
    text = re.sub(r"\*\*|`", "", text).strip(" -.:,|*")
    if len(text) > 170:
        text = text[:170].rsplit(" ", 1)[0] + "..."
    return text[:1].upper() + text[1:]


def findings_in(text: str) -> list:
    """Every finding in one report: id, severity and a title.

    Eight writers used four layouts, so the severity comes from the line when it
    says one and from the heading above it when it does not.
    """
    out, seen, under = [], set(), "low"
    for line in text.splitlines():
        if line.startswith("## ") and out and "Bugs" not in line:
            break                       # what follows only refers back to them
        got = _ID.match(line)
        if not got:
            for word in SEVERITIES:
                if re.match(r"#+ .*\b%s\b" % word, line, re.I):
                    under = word
            continue
        name, rest = got.groups()
        if name in seen:
            continue
        said = _SEVERITY.match(rest)
        severity = said.group(1).lower() if said else under
        rest = rest[said.end():] if said else rest
        if line.startswith("| "):       # a table row: tool, then what happens
            cells = [c.strip() for c in rest.strip("| ").split("|")]
            rest = ": ".join(cells[:2])
        seen.add(name)
        out.append({"id": name, "area": re.sub(r"\d", "", name), "severity": severity,
                    "title": _short(rest)})
    return out


def extract(folder: str) -> list:
    out = []
    for name in sorted(os.listdir(folder)):
        if name.endswith(".md"):
            with open(os.path.join(folder, name), encoding="utf-8") as fh:
                out += findings_in(fh.read())
    return out


def _lines(*where) -> int:
    n = 0
    for folder, ends in where:
        for here, _dirs, names in os.walk(os.path.join(ROOT, folder)):
            for name in names:
                if name.endswith(ends):
                    with open(os.path.join(here, name), encoding="utf-8") as fh:
                        n += sum(1 for _ in fh)
    return n


def measure() -> dict:
    """The sizes that making the app leaner is meant to bring down."""
    sys.path.insert(0, ROOT)
    import app.tasks                                    # noqa: F401
    from app import registry
    from app.page import PAGE
    from core import families
    tasks = registry._TASKS
    tasks = list(tasks.values() if isinstance(tasks, dict) else tasks)
    page = PAGE.encode("utf-8")
    return {"tools": len(tasks),
            "options": sum(len(t.options) for t in tasks),
            "cards": sum(len(f["tasks"]) for f in families.FAMILIES + [families.ALONE]),
            "python_lines": _lines(("app", ".py"), ("core", ".py")),
            "page_lines": _lines(("app/web", (".js", ".css", ".html"))),
            "page_kb": round(len(page) / 1024),
            "page_gzip_kb": round(len(gzip.compress(page, mtime=0)) / 1024)}


def load(name: str) -> dict:
    path = name if name.endswith(".json") else os.path.join(RUNS, name + ".json")
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def distinct(run: dict, status: str = "open") -> list:
    """Findings with repeats joined: one bug two audits met is one bug.

    The group counts as its worst severity, and is open while any of it is.
    """
    groups: dict = {}
    for f in run["findings"]:
        groups.setdefault(f.get("same_as") or f["id"], []).append(f)
    out = []
    for key, same in groups.items():
        states = {f["status"] for f in same}
        now = next(s for s in ("open", "unchecked", "fixed") if s in states)
        if not status or now == status:
            out.append({"id": key, "status": now, "ids": [f["id"] for f in same],
                        "title": same[0]["title"], "area": same[0]["area"],
                        "severity": min((f["severity"] for f in same),
                                        key=SEVERITIES.index)})
    return out


def compare(a: dict, b: dict) -> dict:
    was = {g["id"]: g for g in distinct(a, "")}
    now = {g["id"]: g for g in distinct(b, "")}
    return {
        "fixed": [k for k, g in now.items() if g["status"] == "fixed"
                  and was.get(k, {}).get("status") != "fixed"],
        "back": [k for k, g in now.items() if g["status"] == "open"
                 and was.get(k, {}).get("status") == "fixed"],
        "new": [k for k in now if k not in was],
        "unchecked": [k for k, g in now.items() if g["status"] == "unchecked"],
        "sizes": {k: (a["sizes"].get(k), v) for k, v in b["sizes"].items()}}


def main(argv: list) -> int:
    if argv[:1] == ["extract"] and len(argv) == 2:
        print(json.dumps(extract(argv[1]), indent=1, ensure_ascii=False))
    elif argv[:1] == ["measure"]:
        print(json.dumps(measure(), indent=1))
    elif argv[:1] == ["compare"] and len(argv) == 3:
        a, b = load(argv[1]), load(argv[2])
        got = compare(a, b)
        print(f"{a['name']}  ->  {b['name']}")
        for word in ("fixed", "back", "new", "unchecked"):
            print(f"  {word:<10} {len(got[word]):>4}  {', '.join(got[word][:12])}"
                  f"{' ...' if len(got[word]) > 12 else ''}")
        for key, (x, y) in got["sizes"].items():
            print(f"  {key:<14} {x} -> {y}")
    else:
        print(__doc__)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv[1:]))
