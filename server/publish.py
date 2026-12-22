"""Prepare and atomically publish a release manifest. Network access is never used."""
import argparse
import contextlib
import hashlib
import json
import os
import tempfile
import zipfile
from pathlib import Path
from urllib.parse import urlsplit

from service import MAX_APK, PRIVATE, validate_manifest


def build_manifest(apk, version_code, version_name, apk_url, notes, min_sdk=None):
    # Structural check only; signature/package/version must separately be checked with Android tools.
    apk = Path(apk)
    if apk.suffix.lower() != ".apk":
        raise ValueError("expected .apk file")
    with apk.open("rb") as f:
        before = os.fstat(f.fileno())
        if not 1 <= before.st_size <= MAX_APK:
            raise ValueError("APK size must be 1..256 MiB")
        with zipfile.ZipFile(f) as z:
            if "AndroidManifest.xml" not in z.namelist():
                raise ValueError("APK missing AndroidManifest.xml")
        f.seek(0)
        sha = hashlib.sha256()
        size = 0
        while chunk := f.read(1024 * 1024):
            sha.update(chunk)
            size += len(chunk)
        after = os.fstat(f.fileno())
        if size != before.st_size or (before.st_size, before.st_mtime_ns) != (after.st_size, after.st_mtime_ns):
            raise ValueError("APK changed during hashing")
    digest = sha.hexdigest()
    obj = dict(versionCode=version_code, versionName=version_name, apkUrl=apk_url,
               sha256=digest, sizeBytes=size, notes=notes)
    if min_sdk is not None:
        obj["minSdk"] = min_sdk
    obj = validate_manifest(obj)
    # Content-addressed URL is intentionally required; never replace bytes at an old URL.
    if not urlsplit(apk_url).path.endswith(f"-{digest}.apk"):
        raise ValueError(f"apkUrl must end in -{digest}.apk")
    return obj


def atomic_write(path, payload):
    path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
    fd, tmp = tempfile.mkstemp(prefix=".update-", suffix=".tmp", dir=path.parent)
    try:
        with os.fdopen(fd, "wb") as f:
            f.write(payload)
            f.flush()
            os.fsync(f.fileno())
        os.replace(tmp, path)
    finally:
        with contextlib.suppress(FileNotFoundError):
            os.unlink(tmp)


def publish(directory, manifest):
    manifest = validate_manifest(manifest)
    if not urlsplit(manifest["apkUrl"]).path.endswith(f"-{manifest['sha256']}.apk"):
        raise ValueError("manifest URL must be content-addressed")
    path = Path(directory) / "update.json"
    if path.exists():
        current = validate_manifest(json.loads(path.read_text(encoding="utf-8")))
        if manifest == current:
            return
        if manifest["versionCode"] <= current["versionCode"]:
            raise ValueError("versionCode must increase; rollback requires explicit restore")
        atomic_write(path.with_name("update.previous.json"), path.read_bytes())
    payload = (json.dumps(manifest, indent=2, ensure_ascii=False) + "\n").encode("utf-8")
    atomic_write(path, payload)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--version-code", type=int, required=True)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--apk-url", required=True)
    parser.add_argument("--notes-file", required=True, type=Path)
    parser.add_argument("--min-sdk", type=int)
    parser.add_argument("--data-dir", type=Path, default=PRIVATE)
    parser.add_argument("--publish", action="store_true",
                        help="Publish only after exact signed APK is uploaded and independently checked")
    args = parser.parse_args()
    try:
        manifest = build_manifest(args.apk, args.version_code, args.version_name,
                                  args.apk_url, args.notes_file.read_text(encoding="utf-8-sig"), args.min_sdk)
        if args.publish:
            publish(args.data_dir, manifest)
    except (OSError, ValueError, zipfile.BadZipFile) as error:
        parser.error(str(error))
    print(json.dumps(manifest, ensure_ascii=False, indent=2))
    print("Published." if args.publish else "Preview only; no files changed.")


if __name__ == "__main__":
    main()