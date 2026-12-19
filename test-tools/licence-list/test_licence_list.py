"""Tests for the licence list (task 0231):  python -m unittest -v  (in this folder). Standard library only, no network."""
import io
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

import licence_list as ll


def pkg(licences, ecosystem="maven", name="org.example:lib"):
    return ll.Package(ecosystem, name, "1.0", licences, "https://example.org")


def kinds(p):
    return [f.split(":")[0] for f in ll.flags_for(p)]


class FlagRulesTest(unittest.TestCase):

    def test_no_licence_is_flagged_and_a_stated_one_is_not(self):
        for licences in ([], [""], ["UNLICENSED"], ["UNKNOWN"], ["SEE LICENSE IN LICENSE.md"], ["NOASSERTION"]):
            self.assertEqual(kinds(pkg(licences)), ["NO_LICENCE"], licences)
        self.assertEqual(kinds(pkg(["MIT"])), [])

    def test_copyleft_is_flagged(self):
        for licences in (["GPL-3.0-only"], ["AGPL-3.0"], ["LGPL-2.1"], ["SSPL-1.0"],
                         ["GNU General Public License v3"], ["GNU Lesser General Public License"],
                         ["MIT AND GPL-2.0"], ["Server Side Public License"]):
            self.assertEqual(kinds(pkg(licences)), ["COPYLEFT"], licences)

    def test_copyleft_as_one_choice_or_a_permissive_licence_is_not_flagged(self):
        for licences in (["EPL-2.0", "LGPL-2.1-only"], ["MIT", "GPL-3.0"], ["Apache-2.0"], ["MPL-2.0"], ["EPL-2.0"],
                         ["BSD-3-Clause"], ["CDDL", "GPL-2.0-with-classpath-exception"]):
            self.assertEqual(kinds(pkg(licences)), [], licences)

    def test_a_classpath_exception_is_still_copyleft_and_says_so(self):
        flags = ll.flags_for(pkg(["GPL-2.0-with-classpath-exception"]))
        self.assertEqual(len(flags), 1)
        self.assertTrue(flags[0].startswith("COPYLEFT") and "exception" in flags[0])

    def test_non_commercial_is_flagged_and_an_attribution_licence_is_not(self):
        for licences in (["CC-BY-NC-4.0"], ["CC-BY-NC-SA-4.0"], ["PolyForm-Noncommercial-1.0.0"],
                         ["MIT with Commons Clause"], ["Non-Commercial Use Only"]):
            self.assertIn("NON_COMMERCIAL", kinds(pkg(licences)), licences)
        for licences in (["CC-BY-4.0"], ["CC0-1.0"], ["MIT"]):
            self.assertNotIn("NON_COMMERCIAL", kinds(pkg(licences)), licences)
        self.assertEqual(kinds(pkg(["CC-BY-NC-4.0", "MIT"])), [], "a permissive choice")

    def test_made_in_china_is_flagged_with_its_reason(self):
        for ecosystem, name in (("maven", "com.alibaba:fastjson"), ("maven", "cn.hutool:hutool-all"),
                                ("maven", "com.baomidou:mybatis-plus"), ("npm", "echarts"), ("npm", "antd"),
                                ("npm", "@ant-design/icons"), ("pip", "paddleocr"), ("pip", "PaddlePaddle"),
                                ("model", "qwen2.5vl:7b"), ("model", "deepseek-ocr")):
            flags = ll.flags_for(pkg(["Apache-2.0"], ecosystem, name))
            self.assertEqual([f.split(":")[0] for f in flags], ["CHINA_ORIGIN"], name)
            self.assertIn("China", flags[0])

    def test_other_origins_are_not_flagged(self):
        for ecosystem, name in (("maven", "com.google.guava:guava"), ("maven", "org.apache.pdfbox:pdfbox"),
                                ("maven", "com.cnn:client"), ("npm", "react"), ("npm", "antd-like"),
                                ("npm", "qwen"), ("pip", "numpy"), ("pip", "python-doctr"),
                                ("model", "fast_base (docTR (Mindee, France))")):
            self.assertEqual(kinds(pkg(["MIT"], ecosystem, name)), [], name)

    def test_several_flags_together(self):
        self.assertEqual(kinds(pkg(["AGPL-3.0"], "pip", "paddleocr")), ["COPYLEFT", "CHINA_ORIGIN"])


class NamesTest(unittest.TestCase):

    def test_licence_expressions_and_names(self):
        self.assertEqual(ll.alternatives("(MIT OR Apache-2.0)"), ["MIT", "Apache-2.0"])
        self.assertEqual(ll.alternatives("BSD-3-Clause AND Zlib"), ["BSD-3-Clause AND Zlib"])
        self.assertEqual(ll.alternatives(""), [])
        self.assertEqual(ll.short("The Apache Software License, Version 2.0"), "Apache-2.0")
        self.assertEqual(ll.short("https://www.gnu.org/software/classpath/license.html"),
                         "GPL-2.0-with-classpath-exception")
        self.assertEqual(ll.short("GNU Lesser General Public License v2.1"), "LGPL-2.1")
        self.assertEqual(ll.short("MIT-CMU"), "MIT-CMU")


def nested_jar(entries: dict) -> bytes:
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        for name, data in entries.items():
            z.writestr(name, data)
    return buffer.getvalue()


POM = """<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>{g}</groupId><artifactId>{a}</artifactId>
<version>1.0</version><url>https://example.org/{a}</url>{licences}</project>"""


class ReadersTest(unittest.TestCase):

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())

    def test_the_jar_lists_third_party_libraries_and_leaves_ours_out(self):
        def lib(g, a, licences="", manifest=""):
            props = f"groupId={g}\nartifactId={a}\nversion=1.0\n"
            entries = {f"META-INF/maven/{g}/{a}/pom.properties": props,
                       f"META-INF/maven/{g}/{a}/pom.xml": POM.format(g=g, a=a, licences=licences)}
            if manifest:
                entries["META-INF/MANIFEST.MF"] = manifest
            return nested_jar(entries)
        jar = self.dir / "app.jar"
        with zipfile.ZipFile(jar, "w") as boot:
            boot.writestr("BOOT-INF/lib/one-1.0.jar", lib("org.example", "one",
                          "<licenses><license><name>Apache License, Version 2.0</name></license></licenses>"))
            boot.writestr("BOOT-INF/lib/two-1.0.jar", lib("org.example", "two",
                          manifest="Manifest-Version: 1.0\nBundle-License: MIT;link=https://x\n"))
            boot.writestr("BOOT-INF/lib/ours-1.0.jar", lib("com.securedoc.platform", "ours"))
            boot.writestr("BOOT-INF/lib/core-1.3.0.jar", lib("com.documentplatform.platform", "core"))
            boot.writestr("BOOT-INF/lib/spring-boot-jarmode-tools-4.2.0.jar", nested_jar({"x": "y"}))
            boot.writestr("BOOT-INF/lib/mystery-2.0.jar", nested_jar({"x": "y"}))
        got = {p.name: p for p in ll.maven_packages(jar, self.dir / "m2")}
        self.assertEqual(got["org.example:one"].licences, ["Apache-2.0"])
        self.assertEqual(got["org.example:one"].source, "https://example.org/one")
        self.assertEqual(got["org.example:two"].licences, ["MIT"], "the manifest's Bundle-License")
        self.assertEqual(got["org.springframework.boot:spring-boot-jarmode-tools"].licences, ["Apache-2.0"])
        self.assertEqual(got["mystery-2.0.jar"].licences, [], "unknown: flagged, never guessed")
        self.assertFalse(any("securedoc" in n or "documentplatform" in n for n in got))

    def test_npm_lists_production_packages_only_and_refuses_an_old_lock(self):
        lock = self.dir / "package-lock.json"
        lock.write_text(json.dumps({"lockfileVersion": 3, "packages": {
            "": {"name": "app"},
            "node_modules/react": {"version": "19.0.0", "license": "MIT"},
            "node_modules/vite": {"version": "6.4.6", "license": "MIT", "dev": True},
            "node_modules/maybe": {"version": "1.0.0", "license": "MIT", "devOptional": True},
            "node_modules/odd": {"version": "1.0.0", "license": "(MIT OR GPL-3.0)"}}}))
        got = {p.name: p for p in ll.npm_packages(lock)}
        self.assertEqual(sorted(got), ["odd", "react"])
        self.assertEqual(got["odd"].licences, ["MIT", "GPL-3.0"])
        lock.write_text(json.dumps({"lockfileVersion": 1, "dependencies": {}}))
        with self.assertRaises(ValueError):
            ll.npm_packages(lock)

    def _dist(self, site, name, version, *lines):
        d = site / f"{name}-{version}.dist-info"
        d.mkdir(parents=True)
        (d / "METADATA").write_text("\n".join([f"Name: {name}", f"Version: {version}", *lines]) + "\n\nbody\n")

    def test_pip_follows_the_requirements_and_fails_closed_on_a_missing_one(self):
        site = self.dir / "site"
        self._dist(site, "top", "1.0", "License-Expression: Apache-2.0", "Requires-Dist: dep>=1",
                   "Requires-Dist: winonly; sys_platform == 'win32'", "Requires-Dist: extra-thing; extra == 'dev'",
                   "Project-URL: Changelog, https://example.org/changes", "Project-URL: Source, https://example.org/src")
        self._dist(site, "dep", "2.0", "License: Copyright (c) 2001 Someone, Inc.",
                   "Classifier: License :: OSI Approved :: BSD License")
        self._dist(site, "unrelated", "1.0", "License: MIT")
        req = self.dir / "requirements.txt"
        req.write_text("# comment\ntop==1.0\n")
        got = {p.name: p for p in ll.pip_packages(site, req)}
        self.assertEqual(sorted(got), ["dep", "top"], "only what the requirements need; marked or extra ones skipped")
        self.assertEqual(got["dep"].licences, ["BSD (clauses not stated)"], "the classifier, not the copyright line")
        self.assertEqual(got["top"].source, "https://example.org/src")
        req.write_text("top==1.0\nmissing==1.0\n")
        with self.assertRaises(ValueError):
            ll.pip_packages(site, req)

    def test_the_pinned_model_files_are_listed_with_their_licence(self):
        rs = self.dir / "reading_service.py"
        rs.write_text('DOCTR_MODELS = {\n    "detection": {"file": "fast_base-688a8b34.pt",\n'
                      '                  "url": "https://example.org/models?id=v0.8.1/fast_base-688a8b34.pt"},\n'
                      '    "x": {"file": "other_model-1234.pt", "url": "https://example.org/other"},\n}\n')
        got = ll.model_packages(rs)
        self.assertEqual((got[0].version, got[0].licences), ("v0.8.1", ["Apache-2.0"]))
        self.assertEqual(got[1].licences, [], "an unknown model: no licence, flagged")

    def test_docling_weights_are_listed_with_repo_commit_and_licence_and_one_without_refuses(self):
        pr = self.dir / "page_regions.py"
        pr.write_text('DOCLING_MODELS = {\n    "layout": {"file": "a/model.safetensors", "bytes": 1,\n'
                      '               "repo": "docling-project/docling-layout-heron", "commit": "8f39ad3c0b4c58e9",\n'
                      '               "licence": "Apache-2.0"},\n'
                      '    "tables": {"file": "b", "repo": "docling-project/docling-models", "commit": "fc0f2d45e221",\n'
                      '               "licence": "CDLA-Permissive-2.0"},\n}\n')
        got = ll.docling_models(pr)
        self.assertEqual([(p.ecosystem, p.version, p.licences) for p in got],
                         [("model", "8f39ad3c0b4c", ["Apache-2.0"]), ("model", "fc0f2d45e221", ["CDLA-Permissive-2.0"])])
        self.assertEqual([], [p for p in got if p.flags])
        pr.write_text(pr.read_text().replace('"licence": "Apache-2.0"', '"licence": ""'))
        with self.assertRaises(ValueError):
            ll.docling_models(pr)

    def test_a_package_in_both_environments_is_listed_once(self):
        a = ll.Package("pip", "torch", "2.15.0", ["BSD-3-Clause"], "u")
        b = ll.Package("pip", "Torch", "2.15.0", ["BSD-3-Clause"], "u")
        self.assertEqual(1, len(ll.merged([a], [b])))

    def test_a_pinned_model_record_is_one_row_and_an_incomplete_one_refuses(self):
        record = self.dir / "base-model.json"
        self.assertEqual(ll.pinned_models(record), [], "no record: no row")
        full = {"name": "ExampleBERT-base", "maker": "Example Lab (US)", "licence": "Apache-2.0",
                "revision": "0123abcd", "source": "https://example.org/model", "files": {}}
        record.write_text(json.dumps(full), encoding="utf-8")
        got = ll.pinned_models(record)
        self.assertEqual(len(got), 1)
        self.assertEqual((got[0].ecosystem, got[0].name, got[0].version, got[0].licences, got[0].source),
                         ("model", "ExampleBERT-base (Example Lab (US))", "0123abcd", ["Apache-2.0"],
                          "https://example.org/model"))
        self.assertEqual(kinds(got[0]), [])
        for field in ll.PINNED_MODEL_FIELDS:
            record.write_text(json.dumps({k: v for k, v in full.items() if k != field}), encoding="utf-8")
            with self.assertRaises(ValueError, msg=field):
                ll.pinned_models(record)
        record.write_text("{not json", encoding="utf-8")
        with self.assertRaises(ValueError):
            ll.pinned_models(record)

    def test_a_pinned_model_made_in_china_is_flagged(self):
        record = self.dir / "base-model.json"
        record.write_text(json.dumps({"name": "qwen-tiny", "maker": "Example", "licence": "Apache-2.0",
                                      "revision": "1", "source": "https://example.org"}), encoding="utf-8")
        self.assertEqual(kinds(ll.pinned_models(record)[0]), ["CHINA_ORIGIN"])

    def test_an_install_time_download_is_one_row_each_and_an_incomplete_one_refuses(self):
        record = self.dir / "downloads.json"
        self.assertEqual(ll.install_downloads(record), [], "no record: no row")
        full = {"name": "Example service wrapper", "maker": "Example Foundation (US)", "licence": "Apache-2.0",
                "version": "1.2.3", "source": "https://example.org/download", "used_by": "x"}
        record.write_text(json.dumps({"downloads": [full]}), encoding="utf-8")
        got = ll.install_downloads(record)
        self.assertEqual([(p.ecosystem, p.name, p.version, p.licences, p.source) for p in got],
                         [("download", "Example service wrapper (Example Foundation (US))", "1.2.3", ["Apache-2.0"],
                           "https://example.org/download")])
        self.assertEqual(kinds(got[0]), [])
        for field in ll.DOWNLOAD_FIELDS:
            record.write_text(json.dumps({"downloads": [{k: v for k, v in full.items() if k != field}]}), encoding="utf-8")
            with self.assertRaises(ValueError, msg=field):
                ll.install_downloads(record)
        out = self.dir / "out-downloads"
        record.write_text(json.dumps({"downloads": [full]}), encoding="utf-8")
        ll.write(ll.install_downloads(record), out, {"downloads": "x"})
        md = (out / "THIRD-PARTY-LICENCES.md").read_text(encoding="utf-8")
        self.assertIn("download 1).", md)
        self.assertIn("## Downloaded by the customer at install time (not in the package)", md)
        self.assertIn("| Example service wrapper (Example Foundation (US)) | 1.2.3 | Apache-2.0 |", md)

    def test_the_shipped_download_record_is_complete(self):
        here = Path(__file__).resolve().parents[2]
        got = ll.install_downloads(here / "install/windows-service/downloads.json")
        # Task 0278's procrun, then task 0285's nginx for Windows (the one-machine kit).
        self.assertEqual([p.licences for p in got], [["Apache-2.0"], ["BSD-2-Clause"]])
        self.assertIn("procrun", got[0].name)
        self.assertIn("nginx", got[1].name)

    def test_the_list_is_written_with_the_flagged_ones_first_and_a_missing_source_refuses(self):
        out = self.dir / "out"
        ll.write([pkg(["MIT"], "npm", "react"), pkg(["GPL-3.0"], "npm", "copyleft-thing")], out, {"lock": "x"})
        md = (out / "THIRD-PARTY-LICENCES.md").read_text(encoding="utf-8")
        flagged = md[md.index("## Flagged"):md.index("## Copyleft only")]
        self.assertIn("copyleft-thing", flagged)
        self.assertNotIn("react", flagged)
        self.assertIn("COPYLEFT", (out / "THIRD-PARTY-LICENCES.csv").read_text(encoding="utf-8"))
        missing = self.dir / "nothing"
        self.assertEqual(ll.main(["--jar", str(missing / "app.jar"), "--venv", str(missing), "--out", str(missing)]), 2)
        self.assertFalse((missing / "THIRD-PARTY-LICENCES.md").exists(), "no partial list")

    def test_a_pre_release_version_is_listed_with_its_note_and_a_final_one_is_not(self):
        out = self.dir / "pre"
        fileupload = ll.Package("maven", "org.apache.commons:commons-fileupload2-jakarta-servlet6", "2.0.0-M5",
                                ["Apache-2.0"], "https://commons.apache.org/proper/commons-fileupload/")
        unknown = ll.Package("npm", "some-lib", "3.0.0-beta.2", ["MIT"], "https://example.org")
        final = ll.Package("maven", "org.apache.pdfbox:pdfbox", "3.0.8", ["Apache-2.0"], "https://pdfbox.apache.org/")
        ll.write([fileupload, unknown, final, pkg(["MIT"], "npm", "react")], out, {"lock": "x"})
        md = (out / "THIRD-PARTY-LICENCES.md").read_text(encoding="utf-8")
        section = md[md.index("## Pre-release versions"):md.index("## Backend")]
        self.assertIn("commons-fileupload2-jakarta-servlet6` 2.0.0-M5: milestone, move to 2.0.0 final when released",
                      section)
        self.assertIn("some-lib` 3.0.0-beta.2: no note: ask why it is shipped", section)
        self.assertNotIn("pdfbox", section)
        self.assertNotIn("react", section)
        self.assertEqual([p.name for p, _ in ll.pre_release([final, pkg(["MIT"])])], [])
        for version in ("1.0.0-RC1", "2.0.0-M5", "5.0.0-alpha", "1.2-beta-3", "6.0.0.RC2"):
            self.assertTrue(ll._PRE_RELEASE.search(version), version)
        for version in ("3.0.8", "2.21.0", "1.4.0", "2.0.5", "4.1.2"):
            self.assertFalse(ll._PRE_RELEASE.search(version), version)


if __name__ == "__main__":
    unittest.main()
