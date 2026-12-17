"""Unit tests for make_update_json.py. Run: python3 -m unittest discover -s tools/release

When the optional `jsonschema` package is installed (CI installs it), the written files are also
validated against schemas/ozer-update.schema.json and schemas/ozer-catalog.schema.json.
"""

from __future__ import annotations

import contextlib
import hashlib
import io
import json
import shutil
import tempfile
import unittest
import zipfile
from pathlib import Path

import make_update_json as mu

try:
    import jsonschema
except ImportError:  # optional
    jsonschema = None

SCHEMAS = Path(__file__).resolve().parents[2] / "schemas"
SIGNER = "AB:" * 31 + "CD"  # keytool style; written as lowercase hex without colons


def make_pack(path: Path, manifest: dict[str, object], signed: bool) -> None:
    with zipfile.ZipFile(path, "w") as archive:
        archive.writestr("pack.yaml", "format: ozer-pack/1\n")
        archive.writestr("pack.json", json.dumps(manifest, ensure_ascii=False, sort_keys=True))
        if signed:
            archive.writestr("SIGNATURE", b"\x00" * 64)


class MakeUpdateJsonTest(unittest.TestCase):
    def setUp(self) -> None:
        self.dist = Path(tempfile.mkdtemp(prefix="make-update-")).resolve()
        self.apk = self.dist / "ozer-sheli-0.1.0-alpha.2.apk"
        self.apk.write_bytes(b"apk bytes")
        packs = self.dist / "packs"
        packs.mkdir()
        make_pack(
            packs / "notes-0.1.0.ozpack",
            {"format": "ozer-pack/1", "id": "notes", "version": "0.1.0", "engine": ">=0.1.0",
             "name": {"he": "פתקים", "en": "Notes"}, "category": "productivity/notes", "tools": []},
            signed=True,
        )
        make_pack(
            packs / "core.time.alarms-1.2.0.ozpack",
            {"format": "ozer-pack/1", "id": "core.time.alarms", "version": "1.2.0", "engine": ">=0.1.0 <1.0.0",
             "name": {"he": "שעונים מעוררים"}, "tools": []},
            signed=False,
        )

    def tearDown(self) -> None:
        shutil.rmtree(self.dist)

    def run_main(self, *extra: str) -> tuple[int, str]:
        argv = [
            "--version", "0.1.0-alpha.2", "--version-code", "10002", "--repo", "efrul/ozer-sheli",
            "--apk", str(self.apk), "--signer", SIGNER, "--out-dir", str(self.dist),
            "--published", "2026-12-20T12:00:00Z", *extra,
        ]
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            status = mu.main(argv)
        return status, err.getvalue()

    def read(self, name: str) -> dict[str, object]:
        return json.loads((self.dist / name).read_text(encoding="utf-8"))

    def test_writes_both_files(self) -> None:
        self.assertEqual(self.run_main(), (0, ""))
        base = "https://github.com/efrul/ozer-sheli/releases/download/v0.1.0-alpha.2"
        catalog = self.read("catalog.json")
        self.assertEqual(catalog["format"], "ozer-catalog/1")
        self.assertEqual([p["id"] for p in catalog["packs"]], ["core.time.alarms", "notes"])
        alarms, notes = catalog["packs"]
        self.assertEqual(
            alarms,
            {
                "id": "core.time.alarms",
                "version": "1.2.0",
                "engine": ">=0.1.0 <1.0.0",
                "title": "שעונים מעוררים",
                "url": f"{base}/core.time.alarms-1.2.0.ozpack",
                "sha256": hashlib.sha256((self.dist / "packs/core.time.alarms-1.2.0.ozpack").read_bytes()).hexdigest(),
                "size": (self.dist / "packs/core.time.alarms-1.2.0.ozpack").stat().st_size,
                "signed": False,
            },
        )
        self.assertEqual((notes["category"], notes["signed"], notes["title"]), ("productivity/notes", True, "פתקים"))

        update = self.read("update.json")
        self.assertEqual(update["format"], "ozer-update/1")
        self.assertEqual(update["channel"], "beta")
        self.assertEqual(update["published"], "2026-12-20T12:00:00Z")
        self.assertEqual(
            update["app"],
            {
                "version": "0.1.0-alpha.2",
                "versionCode": 10002,
                "minSdk": 26,
                "url": f"{base}/ozer-sheli-0.1.0-alpha.2.apk",
                "sha256": hashlib.sha256(b"apk bytes").hexdigest(),
                "size": len(b"apk bytes"),
                "signer": "ab" * 31 + "cd",
                "notes": "https://github.com/efrul/ozer-sheli/releases/tag/v0.1.0-alpha.2",
            },
        )
        self.assertEqual(
            update["packs"],
            {"url": f"{base}/catalog.json", "sha256": hashlib.sha256((self.dist / "catalog.json").read_bytes()).hexdigest()},
        )
        self.assertEqual(update["models"], [])
        self.assertIn("פתקים", (self.dist / "catalog.json").read_text(encoding="utf-8"))  # readable UTF-8

    def test_models_channel_and_base_url(self) -> None:
        models = self.dist / "models.json"
        models.write_text(
            json.dumps([{"id": "he-intent-e5s", "version": "1.0.0", "url": "https://huggingface.co/x/m.ozmodel",
                         "sha256": "A" * 64, "size": 121000000, "engine": ">=0.3.0"}]),
            encoding="utf-8",
        )
        status, err = self.run_main("--models", str(models), "--channel", "stable", "--min-sdk", "28",
                                    "--base-url", "https://mirror.example.org/ozer/v0.1.0-alpha.2/")
        self.assertEqual((status, err), (0, ""))
        update = self.read("update.json")
        self.assertEqual(update["channel"], "stable")
        self.assertEqual(update["app"]["minSdk"], 28)
        self.assertEqual(update["app"]["url"], "https://mirror.example.org/ozer/v0.1.0-alpha.2/ozer-sheli-0.1.0-alpha.2.apk")
        self.assertEqual(update["models"][0]["sha256"], "a" * 64)

    def test_no_packs_gives_an_empty_catalog(self) -> None:
        shutil.rmtree(self.dist / "packs")
        self.assertEqual(self.run_main()[0], 0)
        self.assertEqual(self.read("catalog.json")["packs"], [])

    def test_invalid_inputs(self) -> None:
        cases = [
            (("--version-code", "10003"), "does not match"),
            (("--signer", "xyz"), "SHA-256 digest"),
            (("--published", "2026-12-20 12:00"), "--published"),
            (("--repo", "not a repo"), "--repo"),
        ]
        for extra, message in cases:
            with self.subTest(extra):
                status, err = self.run_main(*extra)
                self.assertEqual(status, 1)
                self.assertIn(message, err)

    def test_bad_packs(self) -> None:
        with zipfile.ZipFile(self.dist / "packs" / "broken-0.1.0.ozpack", "w") as archive:
            archive.writestr("pack.yaml", "x: 1\n")
        status, err = self.run_main()
        self.assertEqual(status, 1)
        self.assertIn("broken-0.1.0.ozpack: no pack.json", err)
        (self.dist / "packs" / "broken-0.1.0.ozpack").unlink()
        make_pack(self.dist / "packs" / "notes-0.2.0.ozpack",
                  {"id": "notes", "version": "0.2.0", "engine": ">=0.1.0", "name": {"he": "פתקים"}}, signed=False)
        status, err = self.run_main()
        self.assertEqual(status, 1)
        self.assertIn("more than one .ozpack for pack id(s): notes", err)

    @unittest.skipIf(jsonschema is None, "jsonschema is not installed")
    def test_output_matches_schemas(self) -> None:
        models = self.dist / "models.json"
        models.write_text(
            json.dumps([{"id": "he-intent-e5s", "version": "1.0.0", "url": "https://huggingface.co/x/m.ozmodel",
                         "sha256": "a" * 64, "size": 1, "engine": ">=0.3.0"}]),
            encoding="utf-8",
        )
        self.assertEqual(self.run_main("--models", str(models))[0], 0)
        for name, schema_file in (("update.json", "ozer-update.schema.json"), ("catalog.json", "ozer-catalog.schema.json")):
            with self.subTest(name):
                schema = json.loads((SCHEMAS / schema_file).read_text(encoding="utf-8"))
                jsonschema.Draft202012Validator.check_schema(schema)
                jsonschema.Draft202012Validator(schema).validate(self.read(name))

    @unittest.skipIf(jsonschema is None, "jsonschema is not installed")
    def test_schemas_are_closed(self) -> None:
        self.assertEqual(self.run_main()[0], 0)
        schema = json.loads((SCHEMAS / "ozer-update.schema.json").read_text(encoding="utf-8"))
        update = self.read("update.json")
        update["extra"] = 1
        with self.assertRaises(jsonschema.ValidationError):
            jsonschema.Draft202012Validator(schema).validate(update)


if __name__ == "__main__":
    unittest.main()
