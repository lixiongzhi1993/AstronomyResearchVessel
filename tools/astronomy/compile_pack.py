"""Compile verified UTF-8 JSONL to a replaceable Android SQLite index (stdlib only)."""
import argparse
import json
import os
from pathlib import Path
import re
import sqlite3
import tempfile
from urllib.parse import urlsplit


def normalize(value):
    return re.sub(r"[\s，。！？、；：“”‘’（）「」·,.!?;:'\"()~—…-]", "", value.lower())


def check_text(value, limit):
    if not isinstance(value, str) or not value.strip() or len(value) > limit or "\0" in value:
        raise ValueError(f"expected nonempty text up to {limit} characters")
    if re.search(r"<[^>]+>|data:\w+/|!\[.*?\]\(", value, re.I):
        raise ValueError("plain text only")
    return value.strip()


def compile_pack(paths, output):
    output = Path(output)
    if output.suffix != ".db":
        raise ValueError("output must be a .db file")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent) as temp:
        stage = Path(temp) / "index.db"
        db = sqlite3.connect(stage)
        try:
            db.executescript("""
                PRAGMA user_version=1;
                CREATE TABLE cards(id INTEGER PRIMARY KEY, uid TEXT UNIQUE NOT NULL,
                    name TEXT, kind TEXT, body TEXT, source TEXT, credit TEXT, license TEXT, updated TEXT);
                CREATE TABLE aliases(term TEXT, card_id INTEGER, PRIMARY KEY(term,card_id)) WITHOUT ROWID;
            """)
            for path in paths:
                with open(path, encoding="utf-8-sig") as stream:
                    for num, line in enumerate(stream, 1):
                        try:
                            row = json.loads(line)
                            fields = dict(uid=128, name=100, kind=48, body=6000, source=1024,
                                          credit=120, license=180, updated=10)
                            if set(row) != set(fields) | {"aliases"}:
                                raise ValueError("unexpected or missing fields")
                            values = [check_text(row[k], n) for k, n in fields.items()]
                            url = urlsplit(row["source"])
                            if url.scheme != "https" or not url.hostname or url.username is not None:
                                raise ValueError("expected HTTPS source")
                            if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", row["updated"]):
                                raise ValueError("expected YYYY-MM-DD")
                            aliases = row["aliases"]
                            if not isinstance(aliases, list) or len(aliases) > 64:
                                raise ValueError("invalid aliases")
                            keys = {normalize(check_text(n, 128)) for n in [row["name"], *aliases]}
                            if "" in keys:
                                raise ValueError("empty alias")
                            cid = db.execute("INSERT INTO cards VALUES(NULL,?,?,?,?,?,?,?,?)", values).lastrowid
                            db.executemany("INSERT INTO aliases VALUES(?,?)", ((k, cid) for k in sorted(keys)))
                        except Exception as error:
                            raise ValueError(f"{path}:{num}: {error}") from error
            count = db.execute("SELECT count(*) FROM cards").fetchone()[0]
            if not count:
                raise ValueError("empty input")
            db.commit()
            if db.execute("PRAGMA quick_check").fetchone()[0] != "ok":
                raise ValueError("SQLite check failed")
            collisions = db.execute("SELECT count(*) FROM (SELECT term FROM aliases GROUP BY term HAVING count(*)>1)").fetchone()[0]
        finally:
            db.close()
        os.replace(stage, output)
    print(f"{count} cards, {collisions} ambiguous aliases (excluded at lookup), {output.stat().st_size} bytes")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("inputs", type=Path, nargs="+")
    cli.add_argument("-o", "--output", type=Path, required=True)
    args = cli.parse_args()
    compile_pack(args.inputs, args.output)
