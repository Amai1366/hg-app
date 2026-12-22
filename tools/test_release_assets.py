"""Offline release acceptance tests. No real account, signer, Android SDK or network required."""
import contextlib
import hashlib
import io
import json
import tempfile
import unittest
from argparse import Namespace
from pathlib import Path
from unittest.mock import patch
from urllib.request import Request

import release_assets as r


PIN = "a1" * 32
SIGNER = f"Signer #1 certificate DN: CN=HG Release\nSigner #1 certificate SHA-256 digest: {PIN}\n"
BADGING = "package: name='com.hebeu.jw' versionCode='7' versionName='1.4.0'\nsdkVersion:'26'\n"
GH = "https://github.com/example/release-only"
GITEE = "https://gitee.com/example/release-only"
MIRROR = GITEE + "/releases/download/v7/uploaded.apk"
STABLE = GH + "/releases/latest/download/version.json"


class IdentityTest(unittest.TestCase):
    def test_test_only_manifests_rejected(self):
        r.reject_test_only("")
        r.reject_test_only("  A: android:testOnly(0x01010272)=(type 0x12)0x0")
        for value in ("(type 0x12)0xffffffff", "true", "@ref"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                r.reject_test_only("  A: android:testOnly(0x01010272)=" + value)

    def test_matches_only_verified_signer(self):
        self.assertEqual(r.verify_identity(BADGING, SIGNER, ":".join(["A1"] * 32)), (7, "1.4.0", 26))
        for bad, cert, pin in [
            (BADGING.replace("com.hebeu.jw", "com.hebeu.jw.demo"), SIGNER, PIN),
            (BADGING.replace("versionCode=", "split='config.en' versionCode="), SIGNER, PIN),
            (BADGING + "application-debuggable\n", SIGNER, PIN),
            (BADGING.replace("versionCode='7'", "versionCode='0'"), SIGNER, PIN),
            (BADGING, SIGNER.replace("HG Release", "Android Debug"), PIN),
            (BADGING, SIGNER, "ff" * 32), (BADGING, SIGNER + SIGNER, PIN),
            (BADGING, "", PIN),
        ]:
            with self.subTest(bad=bad, cert=cert, pin=pin), self.assertRaises(ValueError):
                r.verify_identity(bad, cert, pin)


class UrlTest(unittest.TestCase):
    def test_public_permanent_entrypoints_only(self):
        self.assertEqual(r.asset_url(MIRROR), MIRROR)
        for url in (STABLE, GITEE + "/raw/main/version.json"):
            self.assertEqual(r.manifest_url(url), url)
        for url in (GITEE + "/blob/main/version.json", STABLE + "?token=unused", STABLE[:-5] + "Xjson",
                    "https://other.example/raw/main/version.json"):
            with self.subTest(url=url), self.assertRaises(ValueError):
                r.manifest_url(url)
        for url in (MIRROR.replace("https:", "http:"), MIRROR.replace("gitee.com", "gitee.com.attacker.invalid"),
                    MIRROR.replace("v7", "latest"), MIRROR.replace("gitee.com", "user@gitee.com"),
                    MIRROR + "#frag", MIRROR + "?expires=1"):
            with self.subTest(url=url), self.assertRaises(ValueError):
                r.asset_url(url)

    def test_gitee_raw_cdn_is_scoped_to_original_manifest(self):
        h = r.PublicRedirects()
        raw = GITEE + "/raw/master/version.json"
        cdn = "https://raw.giteeusercontent.com/example/release-only/master/version.json"
        same = h.redirect_request(Request(raw), None, 302, "", {}, GITEE + "/next")
        self.assertIsNotNone(h.redirect_request(same, None, 302, "", {}, cdn))
        for origin in (STABLE, MIRROR, raw.replace("/raw/", "/blob/"), raw.replace("version.json", "data.json")):
            with self.subTest(origin=origin), self.assertRaises(ValueError):
                h.redirect_request(Request(origin), None, 302, "", {}, cdn)
        with self.assertRaises(ValueError):
            h.redirect_request(Request(raw), None, 302, "", {}, cdn.replace(".com/", ".com.invalid/"))

    def test_redirect_provider_is_scoped_to_origin(self):
        h = r.PublicRedirects()
        start = Request(STABLE)
        cdn = h.redirect_request(start, None, 302, "", {}, "https://release-assets.githubusercontent.com/blob?exp=1")
        self.assertEqual(cdn.release_origin, "github.com")
        self.assertIsNotNone(h.redirect_request(Request(MIRROR), None, 302, "", {}, "https://foruda.gitee.com/asset?exp=1"))
        for url in ("http://github.com/asset", "https://untrusted.invalid/asset", "https://foruda.gitee.com/asset"):
            with self.subTest(url=url), self.assertRaises(ValueError):
                h.redirect_request(cdn, None, 302, "", {}, url)


class Response(io.BytesIO):
    status = 200


class FakeTransport:
    def __init__(self, payloads):
        self.requests = []
        self.payloads = payloads

    def open(self, req, timeout):
        assert req.get_method() == "GET"
        assert not ({"cookie", "authorization", "referer"} & {k.lower() for k in req.headers})
        self.requests.append(req.full_url)
        return Response(self.payloads[req.full_url])


class BundleTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.body = b"fixture representing an independently verified signed archive"
        self.file = self.root / "signed.apk"
        self.file.write_bytes(self.body)
        self.notes = self.root / "notes.txt"
        self.notes.write_text("修复课表刷新。", encoding="utf-8")
        self.out = self.root / "release"
        self.args = Namespace(apk=self.file, notes=self.notes, build_tools=self.root, cert_sha256=PIN,
                              previous_code=6, previous_manifest=None, github_repo="example/release-only",
                              gitee_apk_url=MIRROR, prefer_gitee=False, out=self.out)
        verifier = patch.object(r, "inspect_apk", return_value=(7, "1.4.0", 26))
        self.sdk = verifier.start()
        self.addCleanup(verifier.stop)

    def prepare(self):
        with contextlib.redirect_stdout(io.StringIO()):
            r.prepare(self.args)
        return json.loads((self.out / "version.json").read_bytes())

    def test_release_bundle_contains_only_two_public_files(self):
        data = self.prepare()
        sha = hashlib.sha256(self.body).hexdigest()
        filename = f"hg-7-{sha}.apk"
        self.assertEqual(sorted(p.name for p in self.out.iterdir()), sorted([filename, "version.json"]))
        self.assertEqual((self.out / filename).read_bytes(), self.body)
        self.assertEqual(data, dict(versionCode=7, versionName="1.4.0", minSdk=26, sha256=sha,
                                    sizeBytes=len(self.body), notes="修复课表刷新。",
                                    apkUrl=GH + "/releases/download/v7/" + filename, apkMirrors=[MIRROR]))
        self.assertNotEqual(self.sdk.call_args.args[0], self.file)

    def test_existing_output_never_overwritten(self):
        self.out.mkdir()
        sentinel = self.out / "mine"
        sentinel.write_text("unchanged")
        with self.assertRaises(ValueError):
            self.prepare()
        self.assertEqual(sentinel.read_text(), "unchanged")
        self.sdk.assert_not_called()

    def test_verification_failure_leaves_no_bundle(self):
        self.sdk.side_effect = ValueError("signature failed")
        with self.assertRaises(ValueError):
            self.prepare()
        self.assertFalse(self.out.exists())
        self.assertEqual(set(self.root.iterdir()), {self.file, self.notes})

    def test_non_increasing_and_untrusted_previous_code_rejected(self):
        self.args.previous_manifest = self.root / "previous.json"
        for invalid in (7, 8, True, "6", None):
            self.args.previous_manifest.write_text(json.dumps({"versionCode": invalid}))
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                self.prepare()
            self.assertFalse(self.out.exists())

    def test_single_host_needs_no_mirrors_field(self):
        self.args.gitee_apk_url = None
        self.assertNotIn("apkMirrors", self.prepare())

    def test_gitee_can_be_preferred_without_losing_github(self):
        self.args.prefer_gitee = True
        data = self.prepare()
        self.assertEqual(data["apkUrl"], MIRROR)
        self.assertTrue(data["apkMirrors"][0].startswith(GH + "/releases/download/v7/"))

    def test_gitee_only_uses_the_supplied_link(self):
        self.args.github_repo = None
        data = self.prepare()
        self.assertEqual(data["apkUrl"], MIRROR)
        self.assertNotIn("apkMirrors", data)

    def test_utf16_limits_and_missing_release_sources(self):
        self.notes.write_text("🍊" * 2001, encoding="utf-8")
        with self.assertRaises(ValueError):
            self.prepare()
        self.assertTrue(r.valid_text("🍊" * 2000, 4000, True))
        self.args.github_repo = self.args.gitee_apk_url = None
        with self.assertRaises(ValueError):
            self.prepare()

    def test_public_and_local_manifests_require_android_compatible_utf8(self):
        self.prepare()
        manifest = self.out / "version.json"
        utf8 = manifest.read_bytes()
        for encoding in ("utf-16", "utf-32", "utf-8-sig"):
            alternate = utf8.decode("utf-8").encode(encoding)
            with self.subTest(source="remote", encoding=encoding), self.assertRaises(ValueError):
                r.verify_public(manifest, [STABLE], FakeTransport({STABLE: alternate}))
            manifest.write_bytes(alternate)
            with self.subTest(source="local", encoding=encoding), self.assertRaises(ValueError):
                r.verify_public(manifest, [], FakeTransport({}))
            manifest.write_bytes(utf8)

    def test_anonymous_check_compares_manifest_and_each_download(self):
        data = self.prepare()
        manifest = self.out / "version.json"
        payloads = {STABLE: manifest.read_bytes(), data["apkUrl"]: self.body, MIRROR: self.body}
        transport = FakeTransport(payloads)
        with contextlib.redirect_stdout(io.StringIO()):
            r.verify_public(manifest, [STABLE], transport)
        self.assertEqual(transport.requests, [STABLE, data["apkUrl"], MIRROR])
        for url, invalid in [(STABLE, b"<html>Sign in</html>"), (STABLE, b"{}"), (MIRROR, self.body[:-1]),
                             (MIRROR, bytes(len(self.body))), (MIRROR, self.body + b"!")]:
            with self.subTest(url=url, invalid=invalid), self.assertRaises(ValueError), contextlib.redirect_stdout(io.StringIO()):
                r.verify_public(manifest, [STABLE], FakeTransport({**payloads, url: invalid}))


if __name__ == "__main__":
    unittest.main()
