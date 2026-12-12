#!/usr/bin/env python3
"""Fetches every pinned third-party source into external/ (engines/engines.lock.json).

  scripts/fetch_engines.py              all sources with a repository
  scripts/fetch_engines.py SDL opengoal only these
  scripts/fetch_engines.py --check      verify existing checkouts are at their pins

Each checkout is shallow at the pinned commit or tag, then its patch/init commands run from the
repository root. Idempotent: a checkout already at its pin with its patches applied is left alone.
"""
import json
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EXTERNAL = ROOT / "external"
LOCK = ROOT / "engines" / "engines.lock.json"


def run(cmd, cwd=None, check=True):
    print("+", " ".join(cmd) if isinstance(cmd, list) else cmd, flush=True)
    return subprocess.run(cmd, cwd=cwd, check=check, shell=isinstance(cmd, str),
                          text=True, capture_output=False)


def head(path: Path) -> str:
    r = subprocess.run(["git", "-C", str(path), "rev-parse", "HEAD"], capture_output=True, text=True)
    return r.stdout.strip()


def resolve(repo: str, ref: str) -> str:
    """Commit a tag/branch points at (a 40-hex ref is returned as is)."""
    if len(ref) == 40 and all(c in "0123456789abcdef" for c in ref):
        return ref
    out = subprocess.run(["git", "ls-remote", repo, ref, f"{ref}^{{}}"], capture_output=True, text=True, check=True).stdout
    lines = [l.split() for l in out.splitlines() if l]
    peeled = [h for h, r in lines if r.endswith("^{}")]
    return (peeled or [lines[0][0]])[0]


def fetch(name: str, spec: dict, check_only: bool) -> bool:
    repo, ref = spec.get("repo"), spec.get("ref")
    if not repo or not ref:
        print(f"- {name}: not pinned yet, skipped ({spec.get('why', '')[:80]}...)")
        return True
    dest = EXTERNAL / name
    want = resolve(repo, ref)
    stamp = dest / ".bolt-pin"
    if dest.exists() and head(dest) == want and stamp.exists() and stamp.read_text().strip() == want:
        print(f"= {name}: at {want[:10]}")
        return True
    if check_only:
        print(f"! {name}: not at pin {want[:10]} (have {head(dest)[:10] if dest.exists() else 'nothing'})")
        return False
    if dest.exists():
        run(["git", "-C", str(dest), "fetch", "--depth", "1", "origin", want])
        run(["git", "-C", str(dest), "checkout", "--force", "FETCH_HEAD"])
        run(["git", "-C", str(dest), "clean", "-fdq"])
    else:
        dest.mkdir(parents=True)
        run(["git", "init", "-q"], cwd=dest)
        run(["git", "remote", "add", "origin", repo], cwd=dest)
        run(["git", "fetch", "--depth", "1", "origin", want], cwd=dest)
        run(["git", "checkout", "-q", "FETCH_HEAD"], cwd=dest)
    if spec.get("submodules"):
        run(["git", "submodule", "update", "--init", "--recursive", "--depth", "1"], cwd=dest)
    for cmd in spec.get("init", []):
        run(cmd, cwd=dest)
    for cmd in spec.get("patch", []):
        run(cmd, cwd=ROOT)
    stamp.write_text(want + "\n")
    return True


def main(argv):
    check_only = "--check" in argv
    names = [a for a in argv if not a.startswith("--")]
    sources = json.loads(LOCK.read_text())["sources"]
    unknown = [n for n in names if n not in sources]
    if unknown:
        sys.exit(f"unknown source(s): {', '.join(unknown)}")
    ok = True
    for name, spec in sources.items():
        if names and name not in names:
            continue
        if spec.get("optional") and not names:
            continue
        ok &= fetch(name, spec, check_only)
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
