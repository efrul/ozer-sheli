#!/usr/bin/env python3
"""Write catalog.json and update.json for a release (docs/platform/updates.md §3).

    python3 tools/release/make_update_json.py \\
        --version 0.1.0-alpha.2 --version-code 10002 --repo efrul/ozer-sheli \\
        --apk dist/ozer-sheli-0.1.0-alpha.2.apk --signer <sha256 of the signing certificate> \\
        --packs-dir dist/packs --out-dir dist

Every pack comes from a .ozpack in --packs-dir; its id, version, engine, name and category are read from
the pack.json inside it, and "signed" means it carries a SIGNATURE entry (docs/skills-system/pack-format.md §1).
SHA-256 digests and sizes are computed here. Download URLs point at the release's assets:
https://github.com/<repo>/releases/download/<tag>/<file> (or --base-url, e.g. for a mirror).
Schemas: schemas/ozer-update.schema.json and schemas/ozer-catalog.schema.json.
Python 3.11+, standard library only. Exit status: 0 written, 1 invalid input.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import sys
import zipfile
from pathlib import Path
from urllib.parse import quote

sys.path.insert(0, str(Path(__file__).resolve().parent))
import version as release_version  # noqa: E402  (tools/release/version.py)

UPDATE_FORMAT = "ozer-update/1"
CATALOG_FORMAT = "ozer-catalog/1"
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
PACK_ID_RE = re.compile(r"^[a-z0-9][a-z0-9._-]*$")
MODEL_ID_RE = PACK_ID_RE
SEMVER_RE = re.compile(
    r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?(?:\+[0-9A-Za-z.-]+)?$"
)
TIMESTAMP_RE = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$")
MODEL_KEYS = ("id", "version", "url", "sha256", "size", "engine")


class InputError(Exception):
    pass


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def normalize_digest(value: str, what: str) -> str:
    """Lowercase hex without separators (apksigner prints that; keytool prints AB:CD:...)."""
    digest = value.strip().replace(":", "").lower()
    if not SHA256_RE.match(digest):
        raise InputError(f"{what} must be a SHA-256 digest (64 hex digits), got {value!r}")
    return digest


def utc_now() -> str:
    return dt.datetime.now(dt.timezone.utc).replace(microsecond=0).strftime("%Y-%m-%dT%H:%M:%SZ")


def asset_url(base_url: str, name: str) -> str:
    return f"{base_url.rstrip('/')}/{quote(name)}"


def read_pack(path: Path) -> dict[str, object]:
    """The catalog fields stored in an .ozpack: id, version, engine, title, category, signed."""
    try:
        with zipfile.ZipFile(path) as archive:
            names = set(archive.namelist())
            if "pack.json" not in names:
                raise InputError(f"{path.name}: no pack.json inside (ozer pack must write it)")
            manifest = json.loads(archive.read("pack.json").decode("utf-8"))
    except (zipfile.BadZipFile, UnicodeDecodeError, json.JSONDecodeError) as e:
        raise InputError(f"{path.name}: not a valid .ozpack ({e})") from None
    if not isinstance(manifest, dict):
        raise InputError(f"{path.name}: pack.json is not an object")
    pack_id, version, engine = manifest.get("id"), manifest.get("version"), manifest.get("engine")
    name = manifest.get("name")
    title = name.get("he") if isinstance(name, dict) else name
    if not isinstance(pack_id, str) or not PACK_ID_RE.match(pack_id):
        raise InputError(f"{path.name}: pack.json has no valid id ({pack_id!r})")
    if not isinstance(version, str) or not SEMVER_RE.match(version):
        raise InputError(f"{path.name}: pack.json has no valid SemVer version ({version!r})")
    if not isinstance(engine, str) or not engine.strip():
        raise InputError(f"{path.name}: pack.json has no engine range")
    if not isinstance(title, str) or not title.strip():
        raise InputError(f"{path.name}: pack.json has no name.he")
    pack: dict[str, object] = {"id": pack_id, "version": version, "engine": engine.strip(), "title": title.strip()}
    category = manifest.get("category")
    if isinstance(category, str) and category.strip():
        pack["category"] = category.strip()
    pack["signed"] = "SIGNATURE" in names
    return pack


def build_catalog(packs_dir: Path | None, base_url: str, published: str) -> dict[str, object]:
    entries = []
    files = sorted(packs_dir.glob("*.ozpack")) if packs_dir and packs_dir.is_dir() else []
    for path in files:
        pack = read_pack(path)
        pack["url"] = asset_url(base_url, path.name)
        pack["sha256"] = sha256_file(path)
        pack["size"] = path.stat().st_size
        entries.append(pack)
    ids = [e["id"] for e in entries]
    duplicates = sorted({i for i in ids if ids.count(i) > 1})
    if duplicates:
        raise InputError(f"more than one .ozpack for pack id(s): {', '.join(map(str, duplicates))}")
    ordered = ("id", "version", "engine", "title", "category", "url", "sha256", "size", "signed")
    return {
        "format": CATALOG_FORMAT,
        "published": published,
        "packs": [{key: e[key] for key in ordered if key in e} for e in sorted(entries, key=lambda e: str(e["id"]))],
    }


def load_models(path: Path | None) -> list[dict[str, object]]:
    if path is None:
        return []
    try:
        models = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as e:
        raise InputError(f"--models: {e}") from None
    if not isinstance(models, list):
        raise InputError("--models must hold a JSON array")
    checked = []
    for i, model in enumerate(models):
        if not isinstance(model, dict) or set(model) != set(MODEL_KEYS):
            raise InputError(f"--models[{i}] must have exactly the keys {', '.join(MODEL_KEYS)}")
        if not isinstance(model["id"], str) or not MODEL_ID_RE.match(model["id"]):
            raise InputError(f"--models[{i}].id is invalid")
        if not isinstance(model["version"], str) or not SEMVER_RE.match(model["version"]):
            raise InputError(f"--models[{i}].version is not SemVer")
        if not isinstance(model["url"], str) or not model["url"].startswith("https://"):
            raise InputError(f"--models[{i}].url must be an https URL")
        if not isinstance(model["size"], int) or isinstance(model["size"], bool) or model["size"] < 1:
            raise InputError(f"--models[{i}].size must be a positive integer")
        if not isinstance(model["engine"], str) or not model["engine"].strip():
            raise InputError(f"--models[{i}].engine must be a version range")
        entry = {key: model[key] for key in MODEL_KEYS}
        entry["sha256"] = normalize_digest(str(model["sha256"]), f"--models[{i}].sha256")
        checked.append(entry)
    return checked


def build_update(
    *,
    version: release_version.Version,
    version_code: int,
    channel: str,
    min_sdk: int,
    apk: Path,
    signer: str,
    base_url: str,
    notes_url: str,
    catalog_url: str,
    catalog_sha256: str,
    models: list[dict[str, object]],
    published: str,
) -> dict[str, object]:
    return {
        "format": UPDATE_FORMAT,
        "channel": channel,
        "published": published,
        "app": {
            "version": version.full,
            "versionCode": version_code,
            "minSdk": min_sdk,
            "url": asset_url(base_url, apk.name),
            "sha256": sha256_file(apk),
            "size": apk.stat().st_size,
            "signer": signer,
            "notes": notes_url,
        },
        "packs": {"url": catalog_url, "sha256": catalog_sha256},
        "models": models,
    }


def write_json(path: Path, data: object) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def parse_args(argv: list[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Write catalog.json and update.json for a release.")
    parser.add_argument("--version", required=True, help="full app version, e.g. 0.1.0-alpha.2")
    parser.add_argument("--version-code", required=True, type=int, help="the APK's versionCode")
    parser.add_argument("--tag", help="release tag (default: v<version>)")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"), help="OWNER/REPO (default: $GITHUB_REPOSITORY)")
    parser.add_argument("--apk", required=True, type=Path, help="the signed APK, named as the release asset")
    parser.add_argument("--signer", required=True, help="SHA-256 of the APK signing certificate")
    parser.add_argument("--min-sdk", type=int, default=26, help="the APK's minSdk (default: 26)")
    parser.add_argument("--channel", choices=("stable", "beta"), help="default: beta for pre-releases, else stable")
    parser.add_argument("--packs-dir", type=Path, help="folder with the .ozpack files (default: <out-dir>/packs)")
    parser.add_argument("--models", type=Path, help="JSON array of model entries (id, version, url, sha256, size, engine)")
    parser.add_argument("--out-dir", type=Path, default=Path("dist"), help="where to write the files (default: dist)")
    parser.add_argument("--base-url", help="download base URL (default: https://github.com/<repo>/releases/download/<tag>)")
    parser.add_argument("--published", help="UTC timestamp YYYY-MM-DDTHH:MM:SSZ (default: now)")
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    try:
        version = release_version.parse_version(args.version)
        if version.code != args.version_code:
            raise InputError(f"versionCode {args.version_code} does not match {version.full} (expected {version.code})")
        tag = args.tag or f"v{version.full}"
        if not args.repo or not re.match(r"^[\w.-]+/[\w.-]+$", args.repo):
            raise InputError(f"--repo must be OWNER/REPO (or set $GITHUB_REPOSITORY), got {args.repo!r}")
        repo_url = f"https://github.com/{args.repo}"
        base_url = args.base_url or f"{repo_url}/releases/download/{quote(tag)}"
        if not base_url.startswith("https://"):
            raise InputError(f"--base-url must be an https URL, got {base_url!r}")
        notes_url = f"{repo_url}/releases/tag/{quote(tag)}"
        if not args.apk.is_file():
            raise InputError(f"APK not found: {args.apk}")
        published = args.published or utc_now()
        if not TIMESTAMP_RE.match(published):
            raise InputError(f"--published must look like 2026-12-20T12:00:00Z, got {published!r}")
        if args.min_sdk < 21:
            raise InputError(f"--min-sdk {args.min_sdk} is implausible")
        signer = normalize_digest(args.signer, "--signer")
        models = load_models(args.models)
        packs_dir = args.packs_dir or args.out_dir / "packs"
        catalog = build_catalog(packs_dir, base_url, published)
        catalog_path = args.out_dir / "catalog.json"
        write_json(catalog_path, catalog)
        update = build_update(
            version=version,
            version_code=args.version_code,
            channel=args.channel or version.channel,
            min_sdk=args.min_sdk,
            apk=args.apk,
            signer=signer,
            base_url=base_url,
            notes_url=notes_url,
            catalog_url=asset_url(base_url, catalog_path.name),
            catalog_sha256=sha256_file(catalog_path),
            models=models,
            published=published,
        )
        write_json(args.out_dir / "update.json", update)
    except InputError as e:
        print(f"make_update_json.py: {e}", file=sys.stderr)
        return 1
    print(
        f"wrote {catalog_path} ({len(catalog['packs'])} pack(s)) and {args.out_dir / 'update.json'} "
        f"(channel {update['channel']}, versionCode {args.version_code})"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
