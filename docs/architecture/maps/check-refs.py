#!/usr/bin/env python3
"""Check every file:line reference in the code maps against the repository.

Usage: python check-refs.py <repo-root> [maps-dir]   (python3 on Linux or macOS)
Prints each broken reference (file not found, or line past the end of the file)
and exits 1 if any are broken; exits 2 if <repo-root> is not a git checkout.
Run it whenever a map changes.

Limits: it proves a line number is inside its file, not that it is the right
line. When a bare file name matches several files, any of them may satisfy it
(it reports how many such references there are). A bare `:N` is read against
the last file named on the same line.
"""
import os
import re
import subprocess
import sys

repo = sys.argv[1]
maps = sys.argv[2] if len(sys.argv) > 2 else os.path.dirname(os.path.abspath(__file__))
run = subprocess.run(["git", "-C", repo, "ls-files"], capture_output=True, text=True)
files = run.stdout.split()
if run.returncode != 0 or not files:
    print(f"not a git checkout with files: {repo}\n{run.stderr.strip()}", file=sys.stderr)
    sys.exit(2)
head = subprocess.run(["git", "-C", repo, "rev-parse", "--short", "HEAD"], capture_output=True, text=True).stdout.strip()
print(f"checking against {repo} at commit {head}", file=sys.stderr)
by_name = {}
for f in files:
    by_name.setdefault(os.path.basename(f), []).append(f)
lines_cache = {}


def length(path):
    if path not in lines_cache:
        with open(os.path.join(repo, path), errors="replace") as fh:
            lines_cache[path] = sum(1 for _ in fh)
    return lines_cache[path]


ref = re.compile(r"([A-Za-z0-9_./-]+\.(?:java|tsx?|xml|ya?ml|ps1|sh|mjs|js|sql|py|json|md|txt))[:#](\d+)(?:-(\d+))?")
bad = total = ambiguous = 0
# A named file, or a bare `:N` / `:N-M` that refers to the last file named on the same line.
token = re.compile(r"([A-Za-z0-9_./-]+\.(?:java|tsx?|xml|ya?ml|ps1|sh|mjs|js|sql|py|json|md|txt))(?=[:#\s`),])|`:(\d+)(?:-(\d+))?`")
for root, _, names in os.walk(maps):
    for name in sorted(names):
        if not name.endswith(".md"):
            continue
        p = os.path.join(root, name)
        for no, line in enumerate(open(p, errors="replace"), 1):
            last = None
            for m in token.finditer(line):
                if m.group(1):
                    path = m.group(1)
                    cands = [f for f in files if f.endswith("/" + path) or f == path] or by_name.get(os.path.basename(path), [])
                    last = (path, cands)
                elif last and last[1] and m.group(2):
                    a, b = int(m.group(2)), int(m.group(3) or m.group(2))
                    total += 1
                    if all(max(a, b) > length(c) for c in last[1]):
                        bad += 1
                        print(f"{os.path.relpath(p, maps)}:{no}: past end ({length(last[1][0])} lines, short ref after {last[0]}): {m.group(0)}")
            for m in ref.finditer(line):
                path, a, b = m.group(1), int(m.group(2)), int(m.group(3) or m.group(2))
                total += 1
                cands = [f for f in files if f.endswith("/" + path) or f == path] or by_name.get(os.path.basename(path), [])
                if not cands:
                    bad += 1
                    print(f"{os.path.relpath(p, maps)}:{no}: no such file: {m.group(0)}")
                    continue
                if a <= 0 or b < a:
                    bad += 1
                    print(f"{os.path.relpath(p, maps)}:{no}: bad range: {m.group(0)}")
                    continue
                if len(cands) > 1:
                    ambiguous += 1
                if all(max(a, b) > length(c) for c in cands):
                    bad += 1
                    print(f"{os.path.relpath(p, maps)}:{no}: past end ({length(cands[0])} lines): {m.group(0)}")
print(f"\n{total} references, {bad} broken, {ambiguous} matched more than one file by name", file=sys.stderr)
sys.exit(1 if bad else 0)
