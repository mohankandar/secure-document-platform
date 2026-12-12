"""0346 step 2: for each LexaVault column used in code, is it ever READ (select list, where, order, join, rs.get, JPA
entity), or only written (insert, update set)? Heuristic: the nearest SQL keyword before each mention.

Usage: python readwrite.py <repo root> <inv.json>
"""
import json
import re
import sys

root, inv = sys.argv[1], sys.argv[2]
report = json.load(open(inv, encoding="utf-8"))
KW = re.compile(r"\b(SELECT|INSERT\s+INTO|VALUES|UPDATE|SET|WHERE|AND|OR|ORDER\s+BY|GROUP\s+BY|JOIN|ON\s+CONFLICT|RETURNING|FROM|HAVING|DO\s+UPDATE|COALESCE|CASE|WHEN|max|min|count|sum)\b", re.I)
texts = {}


def text(p):
    if p not in texts:
        texts[p] = open(root + "/" + p, encoding="utf-8", errors="replace").read()
    return texts[p]


writeonly = []
for name, r in report.items():
    if r["owner"] != "LexaVault tables" or not r["tableFiles"]:
        continue
    for col, v in r["columns"].items():
        if v["jpaFiles"]:
            continue  # JPA: read through the entity; checked by hand
        reads, writes = 0, 0
        rx = re.compile(r"(?<![A-Za-z0-9_.])" + re.escape(col) + r"(?![A-Za-z0-9_])")
        for p in v["files"]:
            s = text(p)
            if "@Entity" in s or "@Table" in s:
                reads += 1  # an entity maps it: counted as read
                continue
            for m in rx.finditer(s):
                before = s[max(0, m.start() - 400):m.start()]
                after = s[m.end():m.end() + 3]
                if re.search(r"get[A-Za-z]*\(\s*\"$", before[-40:]) or re.search(r"getObject\(\s*\"$", before[-30:]):
                    reads += 1
                    continue
                kws = list(KW.finditer(before))
                if not kws:
                    continue
                k = kws[-1].group(1).upper()
                k = re.sub(r"\s+", " ", k)
                if after.lstrip().startswith("=") and k in ("SET", "DO UPDATE"):
                    writes += 1
                elif k in ("INSERT INTO", "VALUES", "SET", "DO UPDATE"):
                    # "SET a = b" where the column is on the right is a read, rare; treat as write
                    writes += 1
                else:
                    reads += 1
        if reads == 0:
            writeonly.append((name, col, writes, v["files"]))

print("LexaVault columns written but never read (heuristic):", len(writeonly))
for n, c, w, f in writeonly:
    print(f"  {n}.{c} writes={w} files={len(f)} {f[:2]}")
