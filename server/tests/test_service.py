import hashlib
import http.client
import json
import sqlite3
import tempfile
import threading
from concurrent.futures import ThreadPoolExecutor
import unittest
import zipfile
from pathlib import Path

from publish import build_manifest, publish
from service import LocalServer, MAX_BODY, validate_feedback, validate_manifest


class ServiceTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.root = Path(self.directory.name)
        self.server = LocalServer(("127.0.0.1", 0), self.root,
                                  max_rows=2, feedback_per_minute=30)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()
        self.directory.cleanup()

    def request(self, method, path, body=None, headers=None):
        connection = http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=5)
        try:
            connection.request(method, path, body=body, headers=headers or {})
            res = connection.getresponse()
            return res.status, json.loads(res.read())
        finally:
            connection.close()

    def feedback(self, **overrides):
        data = {"category": "data", "description": "课表显示异常", "appVersion": "1.0.1", "androidApi": 35}
        data.update(overrides)
        return self.request("POST", "/api/v1/feedback", json.dumps(data).encode(),
                            {"Content-Type": "application/json; charset=utf-8"})

    def manifest(self, version=1):
        apk = self.root / f"fixture-{version}.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("AndroidManifest.xml", f"test fixture {version}")
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        obj = build_manifest(apk, version, str(version), f"https://example.org/apk/hg-{digest}.apk", "修复", 26)
        self.assertEqual(obj["sha256"], digest)
        self.assertEqual(obj["sizeBytes"], apk.stat().st_size)
        return obj

    def test_no_release_and_publish_rollback(self):
        self.assertEqual(self.request("GET", "/api/v1/update.json"), (404, {"error": "no_release"}))
        one = self.manifest()
        publish(self.root, one)
        self.assertEqual(self.request("GET", "/api/v1/update.json"), (200, one))
        two = self.manifest(2)
        publish(self.root, two)
        self.assertEqual(self.request("GET", "/api/v1/update.json"), (200, two))
        with self.assertRaises(ValueError):
            publish(self.root, one)
        self.assertEqual(json.loads((self.root / "update.previous.json").read_text(encoding="utf-8")), one)
        (self.root / "update.previous.json").replace(self.root / "update.json")
        self.assertEqual(self.request("GET", "/api/v1/update.json"), (200, one))
        (self.root / "update.json").unlink()
        self.assertEqual(self.request("GET", "/api/v1/update.json")[0], 404)

    def test_invalid_release_is_not_advertised(self):
        (self.root / "update.json").write_text("{}", encoding="utf-8")
        self.assertEqual(self.request("GET", "/api/v1/update.json")[0], 503)
        for change in ({"apkUrl": "http://example.org/a.apk"}, {"sha256": "0"},
                       {"versionCode": True}, {"sizeBytes": 0}, {"sizeBytes": 256*1024*1024+1}, {"notes": "x"*4001}, {"unknown": 1}):
            with self.subTest(change=change), self.assertRaises(ValueError):
                validate_manifest(self.manifest() | change)

    def test_publish_requires_apk_and_immutable_name(self):
        fake = self.root / "fake.apk"
        fake.write_bytes(b"invalid")
        with self.assertRaises(zipfile.BadZipFile):
            build_manifest(fake, 1, "1", "https://example.org/latest.apk", "notes")
        self.manifest()
        with self.assertRaises(ValueError):
            build_manifest(self.root / "fixture-1.apk", 1, "1", "https://example.org/latest.apk", "notes")

    def test_feedback_persists_optional_contact_without_ip(self):
        code, result = self.feedback()
        self.assertEqual(code, 201)
        self.assertRegex(result["id"], "^[a-f0-9]{32}$")
        code, other = self.feedback(contact="voluntary@example.org", category="suggestion")
        self.assertEqual(code, 201)
        self.assertNotEqual(other["id"], result["id"])
        db = sqlite3.connect(self.root / "feedback.sqlite3")
        try:
            rows = db.execute("SELECT id,contact,description FROM feedback").fetchall()
            columns = {r[1] for r in db.execute("PRAGMA table_info(feedback)")}
            self.assertEqual(columns, {"id","createdAt","category","description","contact","appVersion","androidApi"})
            self.assertIn((result["id"], "", "课表显示异常"), rows)
            self.assertIn((other["id"], "voluntary@example.org", "课表显示异常"), rows)
        finally:
            db.close()

    def test_feedback_rejects_whitespace_missing_wrong_types_unknown_fields(self):
        for change in ({"category": "spam"}, {"description": " "}, {"description": "a"*2001},
                       {"appVersion": ""}, {"androidApi": True}, {"androidApi": 0},
                       {"contact": "a"*121}, {"studentId": "123"}, {"deviceId": "123"},
                       {"description": "\\ud800"}):
            if change == {"description": "\\ud800"}:
                continue
            with self.subTest(change=change):
                self.assertEqual(self.feedback(**change)[0], 400)
        self.assertEqual(self.request("POST", "/api/v1/feedback", b"{}", {"Content-Type":"application/json"})[0], 400)
        self.assertEqual(self.request("POST", "/api/v1/feedback", b'{"description":"\\ud800"}', {"Content-Type":"application/json"})[0], 400)

    def test_feedback_body_content_type_duplicate_json(self):
        self.assertEqual(self.request("POST", "/api/v1/feedback", b"x"*(MAX_BODY+1),
                                      {"Content-Type":"application/json"})[0], 413)
        self.assertEqual(self.request("POST", "/api/v1/feedback", b"{}", {"Content-Type":"text/plain"})[0], 415)
        self.assertEqual(self.request("POST", "/api/v1/feedback", b'{"category":"bug","category":"other"}',
                                      {"Content-Type":"application/json"})[0], 400)
        self.assertEqual(self.request("POST", "/api/v1/feedback", b"bad json",
                                      {"Content-Type":"application/json"})[0], 400)

    def test_capacity_rate_and_no_public_listing(self):
        self.assertEqual(self.feedback()[0], 201)
        self.assertEqual(self.feedback()[0], 201)
        self.assertEqual(self.feedback()[0], 503)
        self.assertEqual(self.request("GET", "/api/v1/feedback")[0], 404)
        self.assertEqual(self.request("GET", "/private/feedback.sqlite3")[0], 404)
        self.server.rate.tokens = 0
        self.assertEqual(self.feedback()[0], 429)
        self.assertEqual(self.request("GET", "/api/v1/update.json")[0], 404)

    def test_concurrent_feedback_capacity(self):
        with ThreadPoolExecutor(max_workers=8) as pool:
            results = list(pool.map(lambda _: self.feedback()[0], range(8)))
        self.assertEqual(results.count(201), 2)
        self.assertEqual(results.count(503), 6)

    def test_feedback_surrogate_and_private_path(self):
        raw = br'{"category":"bug","appVersion":"1","androidApi":35,"description":"\ud800"}'
        self.assertEqual(self.request("POST", "/api/v1/feedback", raw,
                                      {"Content-Type":"application/json"})[0], 400)
        self.assertFalse((self.root / "update.json").exists())

    def test_global_rate_does_not_retain_personal_identifiers(self):
        self.assertFalse(hasattr(self.server.rate, "ips"))
        self.assertEqual(validate_feedback({"category":"bug", "description":"x", "appVersion":"a",
                                            "androidApi":1, "contact":None})["contact"], "")


if __name__ == "__main__":
    unittest.main()