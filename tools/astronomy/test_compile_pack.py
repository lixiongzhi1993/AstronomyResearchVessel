"""Exercise the text package contract without network access."""
import json
from pathlib import Path
import sqlite3
import tempfile
import unittest

from compile_pack import compile_pack, normalize


class PackTest(unittest.TestCase):
    def test_aliases_and_invalid_replacement(self):
        with tempfile.TemporaryDirectory() as folder:
            src = Path(folder) / "sample.jsonl"
            dest = Path(folder) / "knowledge.db"
            row = json.loads(Path(__file__).with_name("example.jsonl").read_bytes())
            row["aliases"].extend(["M 31", "重复项"])
            other = dict(row, uid="test:2", name="测试", aliases=["重复项"])
            src.write_text("\n".join(map(json.dumps, [row, other])), encoding="utf8")
            compile_pack([src], dest)
            db = sqlite3.connect(dest)
            try:
                self.assertEqual(db.execute("pragma user_version").fetchone()[0], 1)
                for alias, count in [("m31", 1), ("M 31", 1), ("重复项", 2), ("不存在", 0)]:
                    hits = db.execute("SELECT name FROM aliases JOIN cards ON cards.id=aliases.card_id WHERE term=?", (normalize(alias),)).fetchall()
                    self.assertEqual(len(hits), count)
            finally:
                db.close()
            prior = dest.read_bytes()
            for bad in [dict(row, body="<video>"), dict(row, image="img"), dict(row, source="file:///abc")]:
                src.write_text(json.dumps(bad), encoding="utf8")
                with self.assertRaises(ValueError):
                    compile_pack([src], dest)
                self.assertEqual(prior, dest.read_bytes())


if __name__ == "__main__":
    unittest.main()
