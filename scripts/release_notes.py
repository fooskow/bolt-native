#!/usr/bin/env python3
"""Release notes for the in-app changelog (the GitHub release body).

  scripts/release_notes.py VERSION_NAME [PREVIOUS_TAG]

1. If CHANGELOG.md has a "## <VERSION_NAME>" section, or a non-empty "## Prossima versione"
   section, that text is used (write it by hand for releases worth explaining).
2. Otherwise, the commit subjects since PREVIOUS_TAG, grouped as "Novità" / "Correzioni" /
   "Altro" by their first word (Aggiungi/Add -> Novità, Correggi/Fix -> Correzioni).
Prints Markdown on stdout.
"""
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def section(text: str, title: str) -> str:
    m = re.search(rf"^## {re.escape(title)}\s*$(.*?)(?=^## |\Z)", text, re.M | re.S)
    return m.group(1).strip() if m else ""


def commits(since: str | None) -> list[str]:
    rng = f"{since}..HEAD" if since else "HEAD~30..HEAD"
    r = subprocess.run(["git", "log", "--no-merges", "--format=%s", rng], cwd=ROOT, capture_output=True, text=True)
    if r.returncode != 0:
        r = subprocess.run(["git", "log", "--no-merges", "--format=%s", "-30"], cwd=ROOT, capture_output=True, text=True)
    return [l.strip() for l in r.stdout.splitlines() if l.strip() and not l.startswith("Merge")]


def main(argv):
    version = argv[0]
    prev = argv[1] if len(argv) > 1 and argv[1] else None
    changelog = ROOT / "CHANGELOG.md"
    text = changelog.read_text() if changelog.exists() else ""
    hand = section(text, version) or section(text, "Prossima versione")
    if hand:
        print(hand)
        return 0
    groups = {"Novità": [], "Correzioni": [], "Altro": []}
    for c in commits(prev):
        w = c.split()[0].lower() if c.split() else ""
        if w.startswith(("aggiung", "add", "nuov", "feat")):
            groups["Novità"].append(c)
        elif w.startswith(("corregg", "fix", "risolv")):
            groups["Correzioni"].append(c)
        else:
            groups["Altro"].append(c)
    out = []
    for title, items in groups.items():
        if items:
            out.append(f"## {title}")
            out += [f"- {i}" for i in items]
    print("\n".join(out) if out else "Aggiornamenti interni.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
