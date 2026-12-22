"""Read and remove feedback locally as JSON lines; never exposed over HTTP."""
import argparse
import json
import sqlite3
import time
from pathlib import Path

from service import PRIVATE


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data-dir", type=Path, default=PRIVATE)
    sub = parser.add_subparsers(dest="command", required=True)
    listing = sub.add_parser("list")
    listing.add_argument("--limit", type=int, default=50)
    remove = sub.add_parser("delete")
    remove.add_argument("id")
    prune = sub.add_parser("prune")
    prune.add_argument("--older-than-days", required=True, type=int)
    args = parser.parse_args()
    if args.command == "list" and not 1 <= args.limit <= 10000:
        parser.error("limit must be 1..10000")
    if args.command == "prune" and args.older_than_days < 1:
        parser.error("days must be positive")
    path = args.data_dir / "feedback.sqlite3"
    if not path.is_file():
        print("No feedback database.")
        return
    with sqlite3.connect(path) as db:
        db.row_factory = sqlite3.Row
        if args.command == "list":
            rows = db.execute("SELECT * FROM feedback ORDER BY createdAt DESC, id DESC LIMIT ?", (args.limit,))
            for row in rows:
                print(json.dumps(dict(row), ensure_ascii=False))
        else:
            db.execute("PRAGMA secure_delete=ON")
            if args.command == "delete":
                result = db.execute("DELETE FROM feedback WHERE id = ?", (args.id,))
            else:
                before = int(time.time()) - args.older_than_days * 86400
                result = db.execute("DELETE FROM feedback WHERE createdAt < ?", (before,))
            print(f"Removed {result.rowcount} feedback record(s). Backups must be managed separately.")


if __name__ == "__main__":
    main()