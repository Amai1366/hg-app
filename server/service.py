"""Small local-only service for update manifests and voluntary feedback (Python 3.10+)."""
import argparse
from contextlib import closing
import json
import re
import sqlite3
import threading
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

PRIVATE = Path(__file__).resolve().parent / "private"
MAX_BODY = 16 * 1024
MAX_MANIFEST = 32 * 1024
MAX_APK = 256 * 1024 * 1024
CATEGORIES = {"bug", "data", "suggestion", "other"}
MAX_VERSION = 2_100_000_000

class Invalid(ValueError):
    pass


def strict_json(raw):
    def pairs(items):
        result = {}
        for key, value in items:
            if key in result:
                raise Invalid("duplicate JSON key")
            result[key] = value
        return result
    def reject_constant(_):
        raise Invalid("nonstandard JSON number")
    return json.loads(raw.decode("utf-8"), object_pairs_hook=pairs,
                      parse_constant=reject_constant)


def checked_text(value, maximum, *, allow_empty=False):
    if not isinstance(value, str):
        raise Invalid("expected string")
    # Reject surrogates and ASCII control characters other than line breaks/tabs.
    value.encode("utf-8")
    if any((ord(c) < 32 and c not in "\n\r\t") or ord(c) == 127 for c in value):
        raise Invalid("control character")
    value = value.strip()
    if (not value and not allow_empty) or len(value.encode("utf-16-le")) // 2 > maximum:
        raise Invalid("invalid text length")
    return value


def checked_int(value, minimum, maximum):
    if type(value) is not int or not minimum <= value <= maximum:
        raise Invalid("invalid integer")
    return value


def validate_manifest(obj):
    required = {"versionCode", "versionName", "apkUrl", "sha256", "sizeBytes", "notes"}
    if not isinstance(obj, dict) or not required <= obj.keys() <= required | {"minSdk"}:
        raise Invalid("invalid manifest keys")
    url = checked_text(obj["apkUrl"], 2048)
    # An unambiguous immutable HTTPS URL; no credentials, query, fragment or path traversal.
    u = urlsplit(url)
    if (u.scheme != "https" or not u.hostname or not u.path.startswith("/")
            or u.username is not None or u.password is not None or u.query or u.fragment
            or any(c.isspace() for c in url) or "\\" in url):
        raise Invalid("apkUrl must be an HTTPS resource URL")
    try:
        _ = u.port
    except ValueError as error:
        raise Invalid("invalid port") from error
    sha = obj["sha256"]
    if not isinstance(sha, str) or not re.fullmatch(r"[0-9a-fA-F]{64}", sha):
        raise Invalid("invalid sha256")
    result = {
        "versionCode": checked_int(obj["versionCode"], 1, MAX_VERSION),
        "versionName": checked_text(obj["versionName"], 64),
        "apkUrl": url,
        "sha256": sha.lower(),
        "sizeBytes": checked_int(obj["sizeBytes"], 1, MAX_APK),
        "notes": checked_text(obj["notes"], 4000, allow_empty=True),
    }
    if "minSdk" in obj:
        result["minSdk"] = checked_int(obj["minSdk"], 1, 1000)
    return result


def validate_feedback(obj):
    required = {"category", "description", "appVersion", "androidApi"}
    if not isinstance(obj, dict) or not required <= obj.keys() <= required | {"contact"}:
        raise Invalid("invalid feedback keys")
    category = checked_text(obj["category"], 32)
    if category not in CATEGORIES:
        raise Invalid("unknown category")
    contact = obj.get("contact")
    if contact is None:
        contact = ""
    return {
        "category": category,
        "description": checked_text(obj["description"], 2000),
        "contact": checked_text(contact, 120, allow_empty=True),
        "appVersion": checked_text(obj["appVersion"], 64),
        "androidApi": checked_int(obj["androidApi"], 1, 1000),
    }


class FeedbackStore:
    def __init__(self, directory, max_rows=10000):
        self.path = Path(directory) / "feedback.sqlite3"
        self.path.parent.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.max_rows = max_rows
        with closing(self.connect()) as db, db:
            db.execute("""CREATE TABLE IF NOT EXISTS feedback (
                id TEXT PRIMARY KEY, createdAt INTEGER NOT NULL, category TEXT NOT NULL,
                description TEXT NOT NULL, contact TEXT NOT NULL,
                appVersion TEXT NOT NULL, androidApi INTEGER NOT NULL
            )""")

    def connect(self):
        return sqlite3.connect(self.path, timeout=5)

    def insert(self, item):
        # BEGIN IMMEDIATE serializes the capacity check and insert.
        with closing(self.connect()) as db, db:
            db.execute("BEGIN IMMEDIATE")
            if db.execute("SELECT COUNT(*) FROM feedback").fetchone()[0] >= self.max_rows:
                return None
            feedback_id = uuid.uuid4().hex
            db.execute("INSERT INTO feedback VALUES (?, ?, ?, ?, ?, ?, ?)", (
                feedback_id, int(time.time()), item["category"], item["description"],
                item["contact"], item["appVersion"], item["androidApi"]))
            return feedback_id


class TokenBucket:
    """Global request limit, no per-person identifiers or IP storage."""
    def __init__(self, per_minute, burst=None):
        self.rate = per_minute / 60
        self.capacity = burst or per_minute
        self.tokens = float(self.capacity)
        self.last = time.monotonic()
        self.lock = threading.Lock()

    def allow(self):
        with self.lock:
            now = time.monotonic()
            self.tokens = min(self.capacity, self.tokens + (now - self.last) * self.rate)
            self.last = now
            if self.tokens < 1:
                return False
            self.tokens -= 1
            return True


class LocalServer(ThreadingHTTPServer):
    # Bounded workers and per-connection timeout; edge proxy must also limit requests.
    daemon_threads = True
    request_queue_size = 32

    def __init__(self, address, directory, *, max_rows=10000, feedback_per_minute=30):
        if address[0] != "127.0.0.1":
            raise ValueError("Service must bind to 127.0.0.1 behind an HTTPS proxy")
        self.directory = Path(directory)
        self.feedback = FeedbackStore(directory, max_rows)
        self.rate = TokenBucket(feedback_per_minute)
        self.slots = threading.BoundedSemaphore(16)
        super().__init__(address, Handler)

    def process_request(self, request, client_address):
        request.settimeout(10)
        if not self.slots.acquire(blocking=False):
            self.shutdown_request(request)
            return
        try:
            super().process_request(request, client_address)
        except BaseException:
            self.slots.release()
            raise

    def process_request_thread(self, request, client_address):
        try:
            super().process_request_thread(request, client_address)
        finally:
            self.slots.release()

    def handle_error(self, request, client_address):
        # No addresses, body contents or traceback in service logs.
        pass


class Handler(BaseHTTPRequestHandler):
    server_version = "HGService"
    sys_version = ""

    def log_message(self, format, *args):
        pass

    def respond(self, code, obj, *, retry_after=None):
        payload = json.dumps(obj, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(payload)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Connection", "close")
        if retry_after is not None:
            self.send_header("Retry-After", str(retry_after))
        self.end_headers()
        self.close_connection = True
        if self.command != "HEAD":
            self.wfile.write(payload)

    def do_GET(self):
        if self.path != "/api/v1/update.json":
            self.respond(404, {"error": "not_found"})
            return
        try:
            with (self.server.directory / "update.json").open("rb") as manifest:
                raw = manifest.read(MAX_MANIFEST + 1)
            if len(raw) > MAX_MANIFEST:
                raise Invalid("manifest too large")
            result = validate_manifest(strict_json(raw))
        except FileNotFoundError:
            self.respond(404, {"error": "no_release"})
            return
        except (OSError, ValueError, RecursionError):
            self.respond(503, {"error": "release_unavailable"})
            return
        self.respond(200, result)

    def do_HEAD(self):
        self.do_GET()

    def do_POST(self):
        if self.path != "/api/v1/feedback":
            self.respond(404, {"error": "not_found"})
            return
        if not self.server.rate.allow():
            self.respond(429, {"error": "rate_limited"}, retry_after=60)
            return
        # Refuse transfer encodings and ambiguous lengths; no compressed body.
        lengths = self.headers.get_all("Content-Length", [])
        types = self.headers.get_all("Content-Type", [])
        if self.headers.get("Transfer-Encoding") or self.headers.get("Content-Encoding"):
            self.respond(400, {"error": "unsupported_encoding"})
            return
        if len(lengths) != 1 or not re.fullmatch(r"[0-9]{1,10}", lengths[0]):
            self.respond(400, {"error": "invalid_content_length"})
            return
        length = int(lengths[0])
        if length <= 0 or length > MAX_BODY:
            self.respond(413, {"error": "body_limit"})
            return
        if len(types) != 1 or types[0].split(";", 1)[0].strip().lower() != "application/json":
            self.respond(415, {"error": "expected_json"})
            return
        try:
            raw = self.rfile.read(length)
            if len(raw) != length:
                raise Invalid("truncated body")
            item = validate_feedback(strict_json(raw))
        except TimeoutError:
            self.respond(408, {"error": "request_timeout"})
            return
        except (ValueError, RecursionError):
            self.respond(400, {"error": "invalid_feedback"})
            return
        try:
            feedback_id = self.server.feedback.insert(item)
        except sqlite3.Error:
            self.respond(503, {"error": "feedback_unavailable"})
            return
        if feedback_id is None:
            self.respond(503, {"error": "feedback_capacity"})
            return
        self.respond(201, {"id": feedback_id})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--data-dir", type=Path, default=PRIVATE)
    parser.add_argument("--max-feedback", type=int, default=10000)
    parser.add_argument("--feedback-per-minute", type=int, default=30)
    args = parser.parse_args()
    if not 1 <= args.port <= 65535 or not 1 <= args.max_feedback <= 1000000 or not 1 <= args.feedback_per_minute <= 600:
        parser.error("invalid port, capacity or feedback rate")
    with LocalServer(("127.0.0.1", args.port), args.data_dir,
                     max_rows=args.max_feedback, feedback_per_minute=args.feedback_per_minute) as httpd:
        print(f"Local service ready: http://127.0.0.1:{args.port} (use HTTPS reverse proxy)")
        try:
            httpd.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()