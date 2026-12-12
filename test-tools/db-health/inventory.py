"""0346 step 1: every LexaVault table and column from the data dictionary, against its use in the main code.

Usage: python inventory.py <repo root> <out.json>
Reads docs/data/DATA-DICTIONARY.md; searches backend/*/src/main (java, sql, xml, yml, properties) but not the
changelogs (db/changelog) or the comments file, so a column only named in its migration counts as not used.
"""
import json
import os
import re
import sys

root, out = sys.argv[1], sys.argv[2]
dic = open(os.path.join(root, "docs/data/DATA-DICTIONARY.md"), encoding="utf-8").read().splitlines()

tables = {}
section = None
current = None
for line in dic:
    if line.startswith("## "):
        section = line[3:].strip()
        current = None
        continue
    if line.startswith("### ") and section and "in detail" in section:
        current = line[4:].strip()
        tables[current] = {"owner": section.replace(", in detail", ""), "columns": [], "fks": [], "indexes": [], "pk": None}
        mode = None
        continue
    if current is None:
        continue
    t = tables[current]
    m = re.match(r"\| `([a-z0-9_]+)` \| ([^|]+) \| (yes)? *\|", line)
    if m:
        t["columns"].append({"name": m.group(1), "type": m.group(2).strip(), "required": bool(m.group(3))})
        continue
    if line.startswith("- Primary key:"):
        t["pk"] = line.split(":", 1)[1].strip()
    elif line.startswith("- Foreign keys"):
        mode = "fks"
    elif line.startswith("- Indexes"):
        mode = "indexes"
    elif line.startswith("- "):
        mode = None
    elif line.startswith("  - ") and mode:
        t[mode].append(line[4:].strip())

# The code corpus.
corpus = []
for dirpath, dirnames, filenames in os.walk(os.path.join(root, "backend")):
    p = dirpath.replace("\\", "/")
    if "/src/test" in p or "/target" in p or "/db/changelog" in p or "/db/comments" in p:
        continue
    if "/src/main" not in p:
        continue
    for f in filenames:
        if f.endswith((".java", ".sql", ".xml", ".yml", ".yaml", ".properties")):
            path = os.path.join(dirpath, f)
            corpus.append((path.replace(root, "").lstrip("\\/").replace("\\", "/"), open(path, encoding="utf-8", errors="replace").read()))

entity_files = [(p, s) for p, s in corpus if "@Entity" in s or "@Table" in s]


def camel(name):
    parts = name.split("_")
    return parts[0] + "".join(x.title() for x in parts[1:])


def files_naming(word, files):
    rx = re.compile(r"(?<![A-Za-z0-9_])" + re.escape(word) + r"(?![A-Za-z0-9_])")
    return [p for p, s in files if rx.search(s)]


report = {}
for name, t in tables.items():
    tfiles = files_naming(name, corpus)
    cols = {}
    for c in t["columns"]:
        hits = files_naming(c["name"], [(p, s) for p, s in corpus if p in tfiles]) if tfiles else []
        jpa = []
        if not hits:
            jpa = [p for p, s in entity_files if p in tfiles and re.search(r"\b" + re.escape(camel(c["name"])) + r"\b", s)]
        cols[c["name"]] = {"files": hits, "jpaFiles": jpa}
    report[name] = {"owner": t["owner"], "tableFiles": tfiles, "columns": cols, "fks": t["fks"],
                    "indexes": t["indexes"], "pk": t["pk"], "columnDefs": t["columns"]}

json.dump(report, open(out, "w", encoding="utf-8"), indent=1)
lv = [n for n, r in report.items() if r["owner"] == "LexaVault tables"]
print("tables", len(report), "lexavault", len(lv))
print("LexaVault tables named in no main code file:", [n for n in lv if not report[n]["tableFiles"]])
unused = [(n, c) for n in lv for c, v in report[n]["columns"].items() if report[n]["tableFiles"] and not v["files"] and not v["jpaFiles"]]
print("LexaVault columns named in no file that names their table:", len(unused))
for n, c in unused:
    print("  ", n, c)
