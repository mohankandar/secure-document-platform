"""0346 step 3: from the dictionary, (a) id columns with no foreign key, (b) foreign keys whose columns lead no index
(a delete of the parent then scans the child), (c) indexes that are a prefix of another index on the same table.

Usage: python keys.py <inv.json>
"""
import json
import re
import sys

report = json.load(open(sys.argv[1], encoding="utf-8"))
tables = set(report)


def index_cols(ix):
    m = re.search(r"btree \(([^)]*)\)", ix)
    if not m:
        return None, ix
    name = ix.split(":")[0].strip("` ")
    return [c.strip().split(" ")[0] for c in m.group(1).split(",")], name


nofk, fknoindex, prefix = [], [], []
for name, r in report.items():
    if r["owner"] != "LexaVault tables":
        continue
    fk_cols = {}
    for fk in r["fks"]:
        m = re.match(r"`([^`]+)` → `([^`]+)` \(([^)]*)\)", fk)
        if m:
            fk_cols[tuple(x.strip() for x in m.group(1).split(","))] = m.group(2)
    fk_single = {c for k in fk_cols for c in k}
    pk = [c.strip(" `") for c in (r["pk"] or "").split(",")]
    for c in r["columnDefs"]:
        n = c["name"]
        if n.endswith("_id") and n not in fk_single and n not in pk and c["type"] == "uuid":
            nofk.append((name, n))
    idx = []
    for ix in r["indexes"]:
        cols, iname = index_cols(ix)
        if cols:
            idx.append((iname, cols, "UNIQUE" in ix.upper()))
    # the primary key and unique constraints count as indexes
    idx.append(("pk", pk, True))
    for k, target in fk_cols.items():
        if not any(list(k) == cols[:len(k)] for _, cols, _ in idx):
            fknoindex.append((name, k, target))
    for a, ca, ua in idx:
        for b, cb, ub in idx:
            if a != b and not ua and len(ca) < len(cb) and cb[:len(ca)] == ca:
                prefix.append((name, a, ca, b, cb))

print("uuid *_id columns with no foreign key:", len(nofk))
for t, c in nofk:
    print("  ", t, c)
print("foreign keys with no index led by their columns:", len(fknoindex))
for t, k, tg in fknoindex:
    print("  ", t, k, "->", tg)
print("non-unique indexes that are a prefix of another index on the same table:", len(prefix))
for t, a, ca, b, cb in prefix:
    print("  ", t, a, ca, "within", b, cb)
