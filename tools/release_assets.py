"""Prepare public release assets offline, or explicitly check them by anonymous HTTPS GET.

No third-party Python dependencies, account tokens, uploads, or git operations.
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import tempfile
import unicodedata
from http.client import HTTPException
from pathlib import Path
from urllib.error import URLError
from urllib.parse import unquote, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener

MAX_APK = 256 * 1024 * 1024
MAX_MANIFEST = 64 * 1024
MAX_CODE = 2_100_000_000
PACKAGE = "com.hebeu.jw"
GH_CDNS = {"github.com", "raw.githubusercontent.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"}
GITEE_CDNS = {"gitee.com", "foruda.gitee.com"}
REPO = r"[A-Za-z0-9_-][A-Za-z0-9_.-]*/[A-Za-z0-9_-][A-Za-z0-9_.-]*"


GITEE_RAW_MANIFEST = re.compile(r"/" + REPO + r"/raw/[^/]+/(?:[^/]+/)*version\.json")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def valid_text(s, limit, multiline=False):
    return (isinstance(s, str) and s.strip() and len(s.encode("utf-16-le")) <= 2 * limit
            and all(unicodedata.category(c) != "Cc" or (multiline and c in "\r\n\t") for c in s))


def verify_identity(badging, signer_report, expected_cert):
    package = re.search(r"^package: (.*)$", badging, re.M)
    attrs = dict(re.findall(r"([\w]+)='([^']*)'", package[1])) if package else {}
    require(attrs.get("name") == PACKAGE and not attrs.get("split"), "wrong package or split APK")
    require(not re.search(r"^application-debuggable\b", badging, re.M), "debuggable APK rejected")
    certs = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$",
                       signer_report, re.M)
    pin = expected_cert.strip().replace(":", "").lower()
    require(re.fullmatch(r"[a-f0-9]{64}", pin) and [s.lower() for s in certs] == [pin],
            "verified signer must match the independently recorded production certificate SHA-256")
    require(not re.search(r"^Signer #\d+ certificate DN:.*\bCN\s*=\s*Android Debug\b",
                          signer_report, re.I | re.M), "Android debug certificate rejected")
    sdk = re.search(r"^sdkVersion:'(\d+)'\s*$", badging, re.M)
    code, name = attrs.get("versionCode", ""), attrs.get("versionName", "")
    require(code.isascii() and code.isdecimal() and 1 <= int(code) <= MAX_CODE, "invalid APK versionCode")
    require(re.fullmatch(r"[0-9A-Za-z][0-9A-Za-z._+-]{0,63}", name), "invalid APK versionName")
    require(sdk and 1 <= int(sdk[1]) <= 1000, "invalid APK minSdk")
    return int(code), name, int(sdk[1])


def reject_test_only(xmltree):
    flag = re.search(r"^\s*A: android:testOnly\b[^=\n]*=(.*)$", xmltree, re.M)
    if flag:
        require(bool(re.fullmatch(r"\(type 0x12\)0x0+|false", flag[1].strip())), "test-only APK rejected")


def inspect_apk(apk, build_tools, pin):
    # Use the official jar, rather than passing APK paths through Windows .bat/cmd quoting.
    aapt = build_tools / ("aapt.exe" if os.name == "nt" else "aapt")
    jar = build_tools / "lib" / "apksigner.jar"
    require(jar.is_file() and aapt.is_file(), "select an installed Android SDK Build Tools directory")
    def run(*cmd):
        proc = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace",
                              timeout=120, check=False)
        require(proc.returncode == 0, f"Android SDK verification failed: {proc.stderr.strip()[:450]}")
        return proc.stdout

    report = run("java", "-jar", jar, "verify", "--print-certs", apk)
    reject_test_only(run(aapt, "dump", "xmltree", apk, "AndroidManifest.xml"))
    return verify_identity(run(aapt, "dump", "badging", apk), report, pin)


def checked_url(url, query=False):
    require(isinstance(url, str) and 0 < len(url) <= (8192 if query else 2048)
            and not any(c.isspace() or unicodedata.category(c) == "Cc" or c == "\\" for c in url),
            "invalid download URL")
    u = urlsplit(url)
    require(u.scheme == "https" and u.hostname and u.netloc == u.hostname
            and "#" not in url and (query or "?" not in url), "need plain public HTTPS URL, no credentials/port/fragment")
    path = unquote(u.path)
    require(not any(s in (".", "..") for s in path.split("/")) and "\\" not in path, "invalid URL path")
    return u


def asset_url(url):
    u = checked_url(url)
    m = re.fullmatch(r"/" + REPO + r"/releases/download/([A-Za-z0-9._+-]+)/[^/]+\.apk", u.path)
    require(u.hostname in {"github.com", "gitee.com"} and m and m[1].lower() != "latest",
            "copy a versioned GitHub/Gitee release attachment download URL (not a web page)")
    return url


def manifest_url(url):
    u = checked_url(url)
    if u.hostname == "github.com" and re.fullmatch(r"/" + REPO + r"/releases/latest/download/version\.json", u.path):
        return url
    require(u.hostname == "gitee.com" and GITEE_RAW_MANIFEST.fullmatch(u.path),
            "use GitHub latest version.json or the actual Gitee raw branch version.json link")
    return url


def digest_stream(stream, limit, copy=None):
    count = 0
    digest = hashlib.sha256()
    while chunk := stream.read(min(1 << 20, limit - count + 1)):
        count += len(chunk)
        require(count <= limit, "APK exceeds expected size")
        digest.update(chunk)
        if copy is not None:
            copy.write(chunk)
    require(count > 0, "empty APK")
    return count, digest.hexdigest()


def prepare(args):
    require(args.github_repo or args.gitee_apk_url, "specify GitHub release repository and/or a copied Gitee APK link")
    if args.github_repo:
        require(re.fullmatch(REPO, args.github_repo), "expected GitHub OWNER/REPO")
    require(not args.prefer_gitee or args.gitee_apk_url, "--prefer-gitee requires a real Gitee attachment URL")
    if args.gitee_apk_url:
        require(checked_url(asset_url(args.gitee_apk_url)).hostname == "gitee.com", "expected a Gitee APK URL")
    previous = args.previous_code
    if args.previous_manifest:
        previous = json.loads(args.previous_manifest.read_text(encoding="utf-8-sig"))["versionCode"]
    require(type(previous) is int and 0 <= previous <= MAX_CODE, "invalid previous versionCode")
    notes = args.notes.read_text(encoding="utf-8-sig").strip()
    require(valid_text(notes, 4000, True), "release notes must be non-empty and fit 4000 UTF-16 units")
    require(args.apk.is_file() and args.apk.suffix.lower() == ".apk", "expected a signed .apk")
    out = args.out.resolve()
    require(not out.exists(), "output already exists; choose a NEW output directory")
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=out.parent) as tmp:
        bundle = Path(tmp) / "bundle"
        bundle.mkdir()
        apk = bundle / "candidate.apk"
        with args.apk.open("rb") as src, apk.open("xb") as dst:
            size, sha = digest_stream(src, MAX_APK, dst)
        # Verify, hash and package the very same copy, never a later replacement of the source.
        code, name, sdk = inspect_apk(apk, args.build_tools.resolve(), args.cert_sha256)
        require(code > previous, f"versionCode {code} must exceed {previous}")
        filename = f"hg-{code}-{sha}.apk"
        apk.rename(bundle / filename)
        urls = []
        if args.github_repo:
            urls.append(asset_url(f"https://github.com/{args.github_repo}/releases/download/v{code}/{filename}"))
        if args.gitee_apk_url:
            urls.append(args.gitee_apk_url)
            if args.prefer_gitee:
                urls.reverse()
        data = dict(versionCode=code, versionName=name, apkUrl=urls[0], sha256=sha,
                    sizeBytes=size, notes=notes, minSdk=sdk)
        if len(urls) > 1:
            data["apkMirrors"] = urls[1:]
        (bundle / "version.json").write_bytes((json.dumps(data, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
        require(not out.exists(), "output appeared during verification; refusing to overwrite")
        bundle.rename(out)
    print(f"Prepared offline: {out}\nGitHub release tag: v{code}\nAPK: {filename}\nBytes: {size}\nSHA-256: {sha}")


class PublicRedirects(HTTPRedirectHandler):
    max_redirections = 4

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        initial = checked_url(req.full_url, query=True)
        origin = getattr(req, "release_origin", initial.hostname)
        is_raw_manifest = getattr(req, "gitee_raw_manifest",
                                  initial.hostname == "gitee.com" and bool(GITEE_RAW_MANIFEST.fullmatch(initial.path)))
        dest = checked_url(newurl, query=True).hostname
        allowed = GH_CDNS if origin == "github.com" else GITEE_CDNS if origin == "gitee.com" else {origin}
        if origin == "gitee.com" and is_raw_manifest:
            allowed = allowed | {"raw.giteeusercontent.com"}
        require(dest in allowed, "refused cross-host download redirect")
        target = super().redirect_request(req, fp, code, msg, headers, newurl)
        target.release_origin = origin
        target.gitee_raw_manifest = is_raw_manifest
        return target


def get(opener, url):
    req = Request(url, headers={"Accept-Encoding": "identity", "User-Agent": "HG-release-check/1"})
    response = opener.open(req, timeout=30)
    if response.status != 200:
        response.close()
        raise ValueError("expected HTTP 200")
    return response


def verify_public(manifest, sources, opener):
    # Expected input is the LOCAL file produced by prepare, not an independently downloaded manifest.
    require(manifest.stat().st_size <= MAX_MANIFEST, "expected manifest too large")
    data = json.loads(manifest.read_bytes().decode("utf-8"))
    size = data["sizeBytes"]
    require(type(size) is int and 1 <= size <= MAX_APK and re.fullmatch(r"[0-9a-f]{64}", data["sha256"]),
            "invalid expected size or SHA-256")
    urls = [asset_url(u) for u in [data["apkUrl"], *data.get("apkMirrors", [])]]
    for url in sources:
        with get(opener, manifest_url(url)) as response:
            payload = response.read(MAX_MANIFEST + 1)
            require(len(payload) <= MAX_MANIFEST, "remote manifest too large")
            require(json.dumps(json.loads(payload.decode("utf-8")), sort_keys=True) == json.dumps(data, sort_keys=True),
                    "public version.json differs from the prepared manifest")
        print(f"OK manifest: {url}")
    for url in urls:
        with get(opener, url) as response:
            actual = digest_stream(response, size)
        require(actual == (size, data["sha256"]), "anonymous GET returned different or incomplete APK bytes")
        print(f"OK APK: {url}")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    cmds = p.add_subparsers(dest="cmd", required=True)
    make = cmds.add_parser("prepare", help="create a NEW bundle directory; works without network")
    make.add_argument("apk", type=Path)
    make.add_argument("--build-tools", type=Path, required=True)
    make.add_argument("--cert-sha256", required=True, help="independently verified production signing certificate fingerprint")
    base = make.add_mutually_exclusive_group(required=True)
    base.add_argument("--previous-code", type=int, help="highest already distributed code (0 only for a genuine first release)")
    base.add_argument("--previous-manifest", type=Path, help="trusted copy of previous highest public version.json")
    make.add_argument("--notes", type=Path, required=True, help="public release notes in UTF-8")
    make.add_argument("--github-repo", help="OWNER/REPO of a PUBLIC repository containing only cleared source or release assets; tag is v<versionCode>")
    make.add_argument("--gitee-apk-url", help="actual copied, version-specific public Gitee attachment URL")
    make.add_argument("--prefer-gitee", action="store_true", help="try the verified Gitee APK before GitHub")
    make.add_argument("--out", type=Path, required=True)
    check = cmds.add_parser("check", help="GET each APK and optionally stable manifest URLs anonymously; never upload")
    check.add_argument("manifest", type=Path, help="local prepared version.json")
    check.add_argument("--manifest-url", action="append", default=[], help="stable manifest entry; repeat for all sources")
    args = p.parse_args()
    try:
        if args.cmd == "prepare":
            prepare(args)
        else:
            verify_public(args.manifest, args.manifest_url, build_opener(PublicRedirects()))
    except (URLError, HTTPException) as exc:
        # Never log a provider-generated, temporarily signed redirect URL.
        p.exit(1, f"Anonymous release GET failed ({type(exc).__name__}).\n")
    except (KeyError, ValueError, OSError, TypeError, subprocess.SubprocessError) as exc:
        p.exit(1, f"Release check failed: {exc}\n")


if __name__ == "__main__":
    main()
