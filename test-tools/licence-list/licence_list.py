"""Task 0231: the third-party licence list for a release (Business-Readiness-Checklist 6.4).

Lists every third-party package LexaVault ships, with name, version, licence and source URL, into one Markdown file
and one CSV, and flags what needs a look before a release:
  - NO_LICENCE   no licence stated (or "UNLICENSED", "UNKNOWN", "SEE LICENSE IN ..."),
  - COPYLEFT     GPL, AGPL, LGPL or SSPL, unless another licence may be chosen instead,
  - NON_COMMERCIAL  a non-commercial licence (CC-BY-NC, Commons Clause, PolyForm Noncommercial, ...),
  - CHINA_ORIGIN a package or model made by a company or organisation based in China (flag only; the reason is listed).

Offline only: it reads what is already on this machine and never downloads.
  - Backend: the built jar (BOOT-INF/lib), each library's own pom, its parents from the local Maven repository.
  - Frontend: package-lock.json (production packages only; npm records each package's licence there).
  - Reading service: the installed packages of its virtual environment, followed from requirements-doctr.txt.
  - docTR model files: the pinned list in reading_service.py.
  - The word labeller's base model: test-tools/labeller-train/base-model.json, when present (task 0256).
  - What the customer downloads at install time: install/windows-service/downloads.json (procrun, task 0278).
Our own code (com.securedoc.*) and platform-core (com.documentplatform.*) are first-party and left out.

    python test-tools/licence-list/licence_list.py --jar backend/securedoc-api/target/securedoc-api-0.1.0-SNAPSHOT.jar
        --venv C:/dev/lexavault/reading-venv --out docs/release

Exit code 0 always when the list was written (flags are for a person to read, not a failure); 2 when a source is
missing or unreadable (fail closed: no partial list is written).
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import os
import re
import sys
import xml.etree.ElementTree as ET
import zipfile
from dataclasses import dataclass, field
from pathlib import Path

FIRST_PARTY_GROUPS = ("com.securedoc", "com.documentplatform")

# Made by a company or organisation based in China. Matched by ecosystem and name (exact, or a prefix ending in
# "*"). Flag only: a person decides. Individuals are never classed by nationality.
CHINA_ORIGIN = [
    ("maven", "com.alibaba:*", "Alibaba Group (China)"),
    ("maven", "com.alibaba.*", "Alibaba Group (China)"),
    ("maven", "com.aliyun*", "Alibaba Cloud (China)"),
    ("maven", "com.tencent*", "Tencent (China)"),
    ("maven", "com.baidu*", "Baidu (China)"),
    ("maven", "com.huawei*", "Huawei (China)"),
    ("maven", "com.bytedance*", "ByteDance (China)"),
    ("maven", "com.baomidou*", "Baomidou / MyBatis-Plus (China)"),
    ("maven", "cn.*", "a cn.* package (China)"),
    ("maven", "org.dromara*", "Dromara community (China)"),
    ("npm", "echarts", "created at Baidu (China); now an Apache Software Foundation project"),
    ("npm", "zrender", "created at Baidu (China); part of Apache ECharts"),
    ("npm", "antd", "Ant Group (China)"),
    ("npm", "@ant-design/*", "Ant Group (China)"),
    ("npm", "@antv/*", "Ant Group (China)"),
    ("npm", "element-plus", "Element team, Ele.me / Alibaba (China)"),
    ("npm", "vant", "Youzan (China)"),
    ("pip", "paddle*", "Baidu (China)"),
    ("pip", "modelscope", "Alibaba (China)"),
    ("pip", "qwen*", "Alibaba (China)"),
    ("pip", "dashscope", "Alibaba Cloud (China)"),
    ("pip", "zhipuai", "Zhipu AI (China)"),
    ("model", "qwen*", "Alibaba (China)"),
    ("model", "deepseek*", "DeepSeek (China)"),
    ("model", "glm*", "Zhipu AI (China)"),
    ("model", "yi-*", "01.AI (China)"),
    ("model", "internvl*", "Shanghai AI Laboratory (China)"),
    ("model", "minicpm*", "ModelBest / OpenBMB (China)"),
]

_COPYLEFT = re.compile(r"\b(A?GPL|LGPL|SSPL)\b|GNU (AFFERO |LESSER |LIBRARY )?GENERAL PUBLIC|SERVER SIDE PUBLIC", re.I)
_NON_COMMERCIAL = re.compile(r"NON-?COMMERCIAL|\bCC-BY(-SA)?-NC\b|COMMONS CLAUSE|POLYFORM-NONCOMMERCIAL|\bBY-NC\b", re.I)
_NO_LICENCE = re.compile(r"^\s*(|UNKNOWN|UNLICENSED|NONE|SEE LICEN[CS]E IN .*|NOASSERTION)\s*$", re.I)


@dataclass
class Package:
    ecosystem: str          # maven, npm, pip, model, download
    name: str
    version: str
    licences: list[str]     # alternatives: any one may be chosen
    source: str
    flags: list[str] = field(default_factory=list)

    @property
    def licence(self) -> str:
        return " OR ".join(self.licences) if self.licences else ""


def alternatives(text: str) -> list[str]:
    """A licence expression's choices: "MIT OR GPL-3.0" and "(MIT OR Apache-2.0)" give two; AND stays one."""
    text = (text or "").strip()
    if text.startswith("(") and text.endswith(")"):
        text = text[1:-1]
    return [p.strip() for p in re.split(r"\s+OR\s+|\s*/\s*(?=[A-Z])", text) if p.strip()] if text else []


def flags_for(pkg: Package) -> list[str]:
    """The flag rules. Copyleft and non-commercial count only when every choice has them."""
    out = []
    choices = [c for c in pkg.licences if c.strip()]
    if not choices or all(_NO_LICENCE.match(c) for c in choices):
        out.append("NO_LICENCE: no licence stated")
    else:
        if all(_COPYLEFT.search(c) for c in choices):
            exception = " (with an exception: " + ", ".join(c for c in choices if "EXCEPTION" in c.upper()) + ")" \
                if any("EXCEPTION" in c.upper() for c in choices) else ""
            out.append("COPYLEFT: " + pkg.licence + exception)
        if all(_NON_COMMERCIAL.search(c) for c in choices):
            out.append("NON_COMMERCIAL: " + pkg.licence)
    origin = china_origin(pkg.ecosystem, pkg.name)
    if origin:
        out.append("CHINA_ORIGIN: " + origin)
    return out


def china_origin(ecosystem: str, name: str) -> str | None:
    lowered = name.lower()
    for eco, pattern, reason in CHINA_ORIGIN:
        if eco != ecosystem:
            continue
        p = pattern.lower()
        if p.endswith("*") and lowered.startswith(p[:-1]) or lowered == p:
            return reason
    return None


# ---- Licence names, made short and comparable (what each ecosystem writes varies) ----

_NAMES = [
    (r"apache.*2", "Apache-2.0"), (r"^mit\b|the mit license|mit license", "MIT"),
    (r"eclipse public license.*2|epl[- ]?2", "EPL-2.0"), (r"eclipse public license.*1|epl[- ]?1", "EPL-1.0"),
    (r"eclipse distribution license|edl", "BSD-3-Clause (EDL-1.0)"),
    (r"gpl2 w/ cpe|gpl.*classpath|classpath exception|gnu.org/software/classpath", "GPL-2.0-with-classpath-exception"),
    (r"lesser general public license.*2\.1|lgpl[- ]?2\.1", "LGPL-2.1"),
    (r"bsd.*3|new bsd|revised bsd", "BSD-3-Clause"), (r"bsd.*2|simplified bsd", "BSD-2-Clause"),
    (r"mozilla public license.*2|mpl[- ]?2", "MPL-2.0"), (r"common development and distribution|cddl", "CDDL"),
    (r"public domain", "Public Domain"), (r"bouncy castle", "MIT (Bouncy Castle)"),
    (r"go license", "BSD-3-Clause (Go)"), (r"universal permissive", "UPL-1.0"),
    (r"^bsd( license)?$", "BSD (clauses not stated)"), (r"isc license", "ISC"),
    (r"python software foundation", "PSF-2.0"),
]


def short(name: str) -> str:
    n = (name or "").strip()
    if re.fullmatch(r"[A-Za-z0-9.+-]+(-only|-or-later)?", n) and len(n) < 40:
        return n  # already an SPDX id
    low = n.lower()
    for pattern, spdx in _NAMES:
        if re.search(pattern, low):
            return spdx
    return n


# ---- Backend: the built jar ----

def _strip_ns(root: ET.Element) -> ET.Element:
    for el in root.iter():
        if "}" in el.tag:
            el.tag = el.tag.split("}", 1)[1]
    return root


def _pom(text: bytes) -> ET.Element:
    return _strip_ns(ET.fromstring(text))


def _local_pom(repo: Path, g: str, a: str, v: str) -> ET.Element | None:
    path = repo / Path(*g.split(".")) / a / v / f"{a}-{v}.pom"
    return _pom(path.read_bytes()) if path.is_file() else None


def _licences_and_url(pom: ET.Element | None, repo: Path, depth: int = 0) -> tuple[list[str], str]:
    if pom is None or depth > 8:
        return [], ""
    licences = [short(l.findtext("name") or l.findtext("url") or "") for l in pom.findall("./licenses/license")]
    url = pom.findtext("./url") or pom.findtext("./scm/url") or ""
    if licences and url:
        return licences, url
    parent = pom.find("./parent")
    if parent is not None:
        p_l, p_u = _licences_and_url(_local_pom(repo, parent.findtext("groupId"), parent.findtext("artifactId"),
                                                parent.findtext("version")), repo, depth + 1)
        return licences or p_l, url or p_u
    return licences, url


def _repo_index(repo: Path) -> dict[str, tuple[str, str, str]]:
    """Jar file name -> (group, artifact, version), from the local Maven repository's layout g/a/v/a-v.jar."""
    index = {}
    for jar in repo.rglob("*.jar"):
        try:
            v_dir, a_dir = jar.parent, jar.parent.parent
            if jar.name == f"{a_dir.name}-{v_dir.name}.jar":
                g = ".".join(a_dir.parent.relative_to(repo).parts)
                index.setdefault(jar.name, (g, a_dir.name, v_dir.name))
        except ValueError:
            continue
    return index


def _manifest(lib: zipfile.ZipFile) -> dict:
    if "META-INF/MANIFEST.MF" not in lib.namelist():
        return {}
    out, last = {}, None
    for line in lib.read("META-INF/MANIFEST.MF").decode("utf-8", "replace").splitlines():
        if line.startswith(" ") and last:
            out[last] += line[1:]
        elif ": " in line:
            last, value = line.split(": ", 1)
            out[last] = value
    return out


# Libraries the build itself adds, in no Maven repository here: coordinates, licence and source.
KNOWN_JARS = {
    "spring-boot-jarmode-tools": ("org.springframework.boot:spring-boot-jarmode-tools", ["Apache-2.0"],
                                  "https://github.com/spring-projects/spring-boot"),
}
_JAR_VERSION = re.compile(r"-(\d[\w.]*)\.jar$")


def maven_packages(jar: Path, repo: Path) -> list[Package]:
    """Each library in the jar. Its coordinates from its own pom.properties, else from the local repository by file
    name; its licence from its pom (and parents), else the jar's Bundle-License."""
    out, index = [], None
    with zipfile.ZipFile(jar) as boot:
        for entry in sorted(n for n in boot.namelist() if n.startswith("BOOT-INF/lib/") and n.endswith(".jar")):
            file = Path(entry).name
            with zipfile.ZipFile(io.BytesIO(boot.read(entry))) as lib:
                manifest = _manifest(lib)
                # Bundle-License: "Apache-2.0;link=...", a licence URL, or several, comma-separated.
                bundle = [short(x.split(";")[0].strip().strip('"'))
                          for x in manifest.get("Bundle-License", "").split(",") if x.strip()]
                coords = []
                for p in (n for n in lib.namelist() if n.startswith("META-INF/maven/") and n.endswith("pom.properties")):
                    kv = dict(line.split("=", 1) for line in lib.read(p).decode("utf-8", "replace").splitlines()
                              if "=" in line and not line.startswith("#"))
                    own = p[:-len("pom.properties")] + "pom.xml"
                    coords.append((kv.get("groupId", ""), kv.get("artifactId", ""), kv.get("version", ""),
                                   _pom(lib.read(own)) if own in lib.namelist() else None))
                known = KNOWN_JARS.get(_JAR_VERSION.sub("", file))
                if not coords and known:
                    version = _JAR_VERSION.search(file)
                    out.append(Package("maven", known[0], version.group(1) if version else "", known[1], known[2]))
                    continue
                if not coords:
                    if index is None:
                        index = _repo_index(repo)
                    g, a, v = index.get(file, ("", "", ""))
                    coords.append((g, a, v, None))
                for g, a, v, pom in coords:
                    if g.startswith(FIRST_PARTY_GROUPS) or (not g and file.startswith(("securedoc-", "platform-"))):
                        continue
                    if pom is None and g:
                        pom = _local_pom(repo, g, a, v)
                    licences, url = _licences_and_url(pom, repo)
                    if not licences and bundle:
                        licences = bundle
                    if not licences and g:  # a module inside another library's jar: its project's licence
                        licences, url2 = _licences_and_url(_local_pom(repo, g, a, v), repo)
                        url = url or url2
                    out.append(Package("maven", f"{g}:{a}" if g else file, v, licences,
                                       url or manifest.get("Bundle-DocURL", "")))
    return out


# ---- Frontend: package-lock.json, production packages ----

def npm_packages(lock: Path) -> list[Package]:
    data = json.loads(lock.read_text(encoding="utf-8"))
    if data.get("lockfileVersion", 0) < 2:
        raise ValueError("package-lock.json version 2 or later is needed (it records licences)")
    out = []
    for path, info in sorted(data.get("packages", {}).items()):
        if not path or info.get("dev") or info.get("devOptional") or info.get("link"):
            continue
        name = info.get("name") or path.split("node_modules/")[-1]
        licence = info.get("license") or ""
        if isinstance(licence, dict):
            licence = licence.get("type", "")
        out.append(Package("npm", name, info.get("version", ""), alternatives(licence),
                           f"https://www.npmjs.com/package/{name}"))
    return out


# ---- Reading service: the virtual environment, followed from its requirements ----

def _norm(name: str) -> str:
    return re.sub(r"[-_.]+", "-", name).lower()


def _metadata(dist: Path) -> dict:
    meta = {"requires": [], "classifiers": [], "urls": []}
    text = (dist / "METADATA").read_text(encoding="utf-8", errors="replace")
    head = text.split("\n\n", 1)[0]
    for line in head.splitlines():
        key, _, value = line.partition(": ")
        if key == "Name": meta["name"] = value
        elif key == "Version": meta["version"] = value
        elif key == "License-Expression": meta["expression"] = value
        elif key == "License": meta["license"] = value
        elif key == "Classifier" and value.startswith("License ::"): meta["classifiers"].append(value)
        elif key == "Home-page": meta["urls"].insert(0, value)
        elif key == "Project-URL":
            # A homepage or source link first; a changelog or donation link only when there is nothing else.
            label, _, url = value.partition(",")
            if label.strip().lower() in ("homepage", "home", "source", "source code", "repository", "code"):
                meta["urls"].insert(0 if not meta.get("home") else 1, url.strip())
                meta["home"] = True
            else:
                meta["urls"].append(url.strip())
        elif key == "Requires-Dist" and "extra ==" not in value:
            # (name, only on some platforms): a marked requirement may be missing here without being a gap.
            meta["requires"].append((re.split(r"[\s;<>=!~\[(]", value, 1)[0], ";" in value))
    return meta


def _pip_licences(meta: dict) -> list[str]:
    if meta.get("expression"):
        return alternatives(meta["expression"])
    names = [short(c.split("::")[-1].strip()) for c in meta["classifiers"] if c.count("::") >= 2]
    lic = (meta.get("license") or "").strip()
    # The License field sometimes holds copyright text: it counts when it names a licence, or nothing else does.
    if lic and len(lic) < 80 and "\n" not in lic and "copyright" not in lic.lower():
        return alternatives(short(lic))
    return names  # none: flagged as no licence stated (a person reads the package's licence file)


def pip_packages(site_packages: Path, requirements: Path) -> list[Package]:
    dists = {}
    for d in site_packages.glob("*.dist-info"):
        if (d / "METADATA").is_file():
            m = _metadata(d)
            dists[_norm(m.get("name", d.name.split("-")[0]))] = m
    roots = [re.split(r"[\s<>=!~\[;]", l.strip(), 1)[0] for l in requirements.read_text(encoding="utf-8").splitlines()
             if l.strip() and not l.lstrip().startswith("#")]
    seen, todo = set(), [_norm(r) for r in roots]
    while todo:
        name = todo.pop()
        if name in seen:
            continue
        if name not in dists:
            raise ValueError(f"the reading service needs {name}, which is not installed in the environment given")
        seen.add(name)
        todo.extend(_norm(r) for r, marked in dists[name]["requires"] if _norm(r) in dists or not marked)
    out = []
    for name in sorted(seen):
        m = dists[name]
        out.append(Package("pip", m.get("name", name), m.get("version", ""), _pip_licences(m),
                           (m["urls"] or [f"https://pypi.org/project/{m.get('name', name)}/"])[0]))
    return out


# ---- docTR model files ----

KNOWN_MODELS = {
    "fast_base": ("Apache-2.0", "docTR (Mindee, France)"),
    "crnn_vgg16_bn": ("Apache-2.0", "docTR (Mindee, France)"),
}


def model_packages(reading_service: Path) -> list[Package]:
    text = reading_service.read_text(encoding="utf-8")
    block = re.search(r"DOCTR_MODELS = \{(.*?)\n\}", text, re.S)
    if not block:
        raise ValueError("DOCTR_MODELS not found in reading_service.py")
    out = []
    for file, url in re.findall(r'"file": "([^"]+)".*?"url": "([^"]+)"', block.group(1), re.S):
        arch = file.rsplit("-", 1)[0]
        licence, maker = KNOWN_MODELS.get(arch, ("", ""))
        version = re.search(r"id=(v[\d.]+)/", url)
        out.append(Package("model", f"{arch} ({maker})" if maker else arch,
                           version.group(1) if version else "", [licence] if licence else [], url))
    return out


def docling_models(page_regions: Path) -> list[Package]:
    """Task 0295 (owner 9 Dec 08:50): Docling's pinned weights (`reading-service/page_regions.py DOCLING_MODELS`), each a
    `model` row: repository, commit, licence. A weight without its licence or commit refuses."""
    text = page_regions.read_text(encoding="utf-8")
    block = re.search(r"DOCLING_MODELS = \{(.*?)\n\}", text, re.S)
    if not block:
        raise ValueError("DOCLING_MODELS not found in page_regions.py")
    out = []
    for entry in re.findall(r'"\w+": \{(.*?)\}', block.group(1), re.S):
        fields = dict(re.findall(r'"(repo|commit|licence)": "([^"]*)"', entry))
        if not all(fields.get(f) for f in ("repo", "commit", "licence")):
            raise ValueError("page_regions.py: a Docling weight without its repo, commit or licence")
        out.append(Package("model", f"{fields['repo']} (Docling, IBM)", fields["commit"][:12], [fields["licence"]],
                           f"https://huggingface.co/{fields['repo']}"))
    return out


def merged(*groups: list[Package]) -> list[Package]:
    """Packages of several groups, each (ecosystem, name, version) once."""
    out, seen = [], set()
    for group in groups:
        for p in group:
            key = (p.ecosystem, p.name.lower(), p.version)
            if key not in seen:
                seen.add(key)
                out.append(p)
    return out


# ---- Pinned model files described by a JSON record (the word labeller's base model, task 0256) ----

PINNED_MODEL_FIELDS = ("name", "maker", "licence", "revision", "source")


def pinned_models(record: Path) -> list[Package]:
    """Task 0231 (A's request 6 Dec 09:52): a model pinned in a JSON record (`test-tools/labeller-train/base-model.json`)
    is a `model` row: name (maker), revision, licence, source. No record: no row. A record without one of
    PINNED_MODEL_FIELDS refuses (a model is never listed without its licence)."""
    if not record.is_file():
        return []
    data = json.loads(record.read_text(encoding="utf-8"))
    missing = [f for f in PINNED_MODEL_FIELDS if not str(data.get(f) or "").strip()]
    if missing:
        raise ValueError(f"{record.name}: missing {', '.join(missing)}")
    return [Package("model", f"{data['name']} ({data['maker']})", data["revision"], [data["licence"]], data["source"])]


# ---- What the customer downloads at install time (task 0278) ----

DOWNLOAD_FIELDS = ("name", "maker", "licence", "version", "source")


def install_downloads(record: Path) -> list[Package]:
    """Task 0278 (design chat 7 Dec 06:58): a tool the customer downloads at install time is not in the package, but
    is listed: a `download` row each (name (maker), version, licence, source). No record: no row. An entry without one
    of DOWNLOAD_FIELDS refuses."""
    if not record.is_file():
        return []
    data = json.loads(record.read_text(encoding="utf-8"))
    out = []
    for i, entry in enumerate(data.get("downloads") or []):
        missing = [f for f in DOWNLOAD_FIELDS if not str(entry.get(f) or "").strip()]
        if missing:
            raise ValueError(f"{record.name}: download {i + 1} missing {', '.join(missing)}")
        out.append(Package("download", f"{entry['name']} ({entry['maker']})", entry["version"], [entry["licence"]],
                           entry["source"]))
    return out


# ---- Pre-release versions (R27-C2b, design chat 18 Dec 07:33) ----

# A milestone, alpha, beta or release-candidate version: shipped only with the design chat's permission and listed so
# the move to the final release is not forgotten.
_PRE_RELEASE = re.compile(r"(?i)[-.](M\d+|alpha|beta|RC\d*|milestone)([-.]?\d+)*$")

PRE_RELEASE_NOTES = {
    "org.apache.commons:commons-fileupload2-jakarta-servlet6": "milestone, move to 2.0.0 final when released",
    "org.apache.commons:commons-fileupload2-core": "milestone, move to 2.0.0 final when released",
}


def pre_release(packages: list[Package]) -> list[tuple[Package, str]]:
    """Each package whose version is a pre-release, with its note (none: "no note: ask why it is shipped")."""
    return [(p, PRE_RELEASE_NOTES.get(p.name, "no note: ask why it is shipped"))
            for p in packages if _PRE_RELEASE.search(p.version or "")]


# ---- Output ----

def write(packages: list[Package], out_dir: Path, sources: dict) -> None:
    for p in packages:
        p.flags = flags_for(p)
    out_dir.mkdir(parents=True, exist_ok=True)
    with open(out_dir / "THIRD-PARTY-LICENCES.csv", "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["ecosystem", "name", "version", "licence", "source", "flags"])
        for p in packages:
            w.writerow([p.ecosystem, p.name, p.version, p.licence, p.source, "; ".join(p.flags)])
    flagged = [p for p in packages if p.flags]
    lines = ["# Third-party licences", "",
             "Generated by `test-tools/licence-list/licence_list.py` (task 0231). **Do not edit by hand**; run the script "
             "on the release build and commit. Our own code and platform-core are first-party and not listed.", "",
             "Sources:", ""] + [f"- {k}: `{v}`" for k, v in sources.items()] + ["",
             f"Packages: {len(packages)} (" + ", ".join(f"{e} {sum(1 for p in packages if p.ecosystem == e)}"
                                                         for e in ("maven", "npm", "pip", "model", "download")) + f"). Flagged: {len(flagged)}.",
             "", "## Flagged (a person checks each before a release)", ""]
    if flagged:
        lines += ["| Ecosystem | Package | Version | Licence | Why |", "|---|---|---|---|---|"]
        lines += [f"| {p.ecosystem} | {p.name} | {p.version} | {p.licence or '-'} | {'; '.join(p.flags)} |" for p in flagged]
    else:
        lines.append("None.")
    # Not flagged, because another licence may be chosen; listed so a person can confirm it really is a choice (a
    # Maven pom's several licences are read as a choice).
    choice = [p for p in packages if len(p.licences) > 1 and any(_COPYLEFT.search(c) for c in p.licences)]
    lines += ["", "## Copyleft only as one choice (not flagged; confirm it is a choice)", ""]
    lines += [f"- {p.ecosystem} `{p.name}` {p.version}: {p.licence}" for p in choice] or ["None."]
    lines += ["", "## Pre-release versions (move to the final release)", ""]
    lines += [f"- {p.ecosystem} `{p.name}` {p.version}: {note}" for p, note in pre_release(packages)] or ["None."]
    for eco, title in (("maven", "Backend (Maven, in the application jar)"), ("npm", "Frontend (npm, production)"),
                       ("pip", "Reading service (pip)"), ("model", "Model files"),
                       ("download", "Downloaded by the customer at install time (not in the package)")):
        lines += ["", f"## {title}", "", "| Package | Version | Licence | Source |", "|---|---|---|---|"]
        lines += [f"| {p.name} | {p.version} | {p.licence or '-'} | {p.source or '-'} |"
                  for p in packages if p.ecosystem == eco]
    (out_dir / "THIRD-PARTY-LICENCES.md").write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")


def main(argv=None) -> int:
    here = Path(__file__).resolve().parents[2]
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--jar", required=True, help="the built application jar (securedoc-api)")
    ap.add_argument("--m2", default=str(Path.home() / ".m2" / "repository"), help="the local Maven repository")
    ap.add_argument("--lock", default=str(here / "frontend/securedoc-ui/package-lock.json"))
    ap.add_argument("--venv", required=True, help="the reading service's virtual environment (python-doctr installed)")
    ap.add_argument("--requirements", default=str(here / "reading-service/requirements-doctr.txt"))
    ap.add_argument("--reading-service", default=str(here / "reading-service/reading_service.py"))
    ap.add_argument("--regions-venv", default="",
                    help="task 0295: the environment with Docling installed (requirements-docling.txt); "
                         "its packages and Docling's pinned weights are listed (skipped when not given)")
    ap.add_argument("--regions-requirements", default=str(here / "reading-service/requirements-docling.txt"))
    ap.add_argument("--page-regions", default=str(here / "reading-service/page_regions.py"))
    ap.add_argument("--base-model", default=str(here / "test-tools/labeller-train/base-model.json"),
                    help="the word labeller's pinned base model record (skipped when absent)")
    ap.add_argument("--downloads", default=str(here / "install/windows-service/downloads.json"),
                    help="what the customer downloads at install time (skipped when absent)")
    ap.add_argument("--out", default=str(here / "docs/release"))
    a = ap.parse_args(argv)
    venv = Path(a.venv)
    site = venv / "Lib" / "site-packages"
    if not site.is_dir():
        site = next(iter(sorted(venv.glob("lib/python*/site-packages"))), site)
    try:
        regions = []
        if a.regions_venv:
            rv = Path(a.regions_venv)
            rsite = rv / "Lib" / "site-packages"
            if not rsite.is_dir():
                rsite = next(iter(sorted(rv.glob("lib/python*/site-packages"))), rsite)
            regions = pip_packages(rsite, Path(a.regions_requirements)) + docling_models(Path(a.page_regions))
        # A package both environments hold is listed once.
        packages = merged(maven_packages(Path(a.jar), Path(a.m2)), npm_packages(Path(a.lock)),
                          pip_packages(site, Path(a.requirements)), regions,
                          model_packages(Path(a.reading_service)), pinned_models(Path(a.base_model)),
                          install_downloads(Path(a.downloads)))
    except (OSError, ValueError, zipfile.BadZipFile, ET.ParseError) as e:
        print(f"LICENCE_LIST_REFUSED {type(e).__name__}: {e}", file=sys.stderr)
        return 2
    write(packages, Path(a.out), {"jar": Path(a.jar).name, "lock": "frontend/securedoc-ui/package-lock.json",
                                  "requirements": "reading-service/requirements-doctr.txt"
                                                  + (", reading-service/requirements-docling.txt" if a.regions_venv else ""),
                                  "models": "reading-service/reading_service.py DOCTR_MODELS"
                                            + (", reading-service/page_regions.py DOCLING_MODELS" if a.regions_venv else "")
                                            + (", test-tools/labeller-train/base-model.json"
                                               if Path(a.base_model).is_file() else ""),
                                  **({"downloads": "install/windows-service/downloads.json"}
                                     if Path(a.downloads).is_file() else {})})
    flagged = sum(1 for p in packages if p.flags)
    print(f"LICENCE_LIST_WRITTEN packages={len(packages)} flagged={flagged} out={a.out}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
