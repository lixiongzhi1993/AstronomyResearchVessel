"""Check LocalAstronomy against a legacy read-only pack, including Android's scan-only plan."""
from contextlib import closing
from pathlib import Path
import re
import sqlite3
import unittest

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'app/src/main/java/com/spacetraveler/companion/adapter/LocalAstronomy.kt'
BUNDLED = ROOT / 'app/src/main/assets/astronomy/knowledge.db'
OLD_QUERY = """
    SELECT c.uid,c.name,c.kind,group_concat(a.term,'|')
    FROM cards c LEFT JOIN aliases a ON a.card_id=c.id
    WHERE c.uid NOT LIKE 'concept:%' OR c.uid IN ('concept:milky-way','concept:local-group')
    GROUP BY c.id
"""


def statements():
    source = SOURCE.read_text(encoding='utf-8')
    return dict(re.findall(r'private const val (SEARCH_\w+) = """(.*?)"""', source, re.S))


def read_cards(db):
    queries = statements()
    aliases = dict(db.execute(queries['SEARCH_ALIASES']))
    return [(uid, name, kind, aliases.pop(key, None))
            for uid, name, kind, key in db.execute(queries['SEARCH_CARDS'])]


def semantics(rows):
    return [(uid, name, kind, sorted((terms or '').split('|'))) for uid, name, kind, terms in rows]


class IndexQueriesTest(unittest.TestCase):
    def test_sparse_ids_same_alias_and_empty_lists(self):
        with closing(sqlite3.connect(':memory:')) as db:
            db.executescript("""
                PRAGMA automatic_index=OFF;
                CREATE TABLE cards(id INTEGER PRIMARY KEY, uid TEXT UNIQUE NOT NULL, name TEXT, kind TEXT);
                CREATE TABLE aliases(term TEXT, card_id INTEGER, PRIMARY KEY(term,card_id)) WITHOUT ROWID;
                INSERT INTO cards VALUES
                    (5, 'x:a','灰原','行星'), (14, 'x:b','故乡','行星'),
                    (17, 'concept:skip','过渡','概念'), (19, 'concept:milky-way','银河系','星系'),
                    (23, 'concept:local-group','本星系群','星系群'), (2147483666, 'x:last','空','行星');
                INSERT INTO aliases VALUES
                    ('planet',14),('planet',5),('mars',5),('home',14),
                    ('hidden',17),('milky way',19),('orphan',18),('long id',2147483666);
                PRAGMA query_only=ON;
            """)
            actual = read_cards(db)
            self.assertEqual(semantics(actual), semantics(db.execute(OLD_QUERY)))
            self.assertEqual([row[0] for row in actual],
                             ['x:a','x:b','concept:milky-way','concept:local-group','x:last'])
            self.assertIsNone(actual[3][3])
            self.assertEqual(actual[-1][3], 'long id')

    def test_same_results_as_shipped_pack(self):
        with closing(sqlite3.connect(BUNDLED.resolve().as_uri() + '?immutable=1&mode=ro', uri=True)) as db:
            self.assertEqual(db.execute('PRAGMA user_version').fetchone(), (1,))
            expected = semantics(db.execute(OLD_QUERY))
            db.execute('PRAGMA automatic_index=OFF')
            self.assertEqual(semantics(read_cards(db)), expected)

    def test_no_per_card_alias_scan_without_an_index(self):
        with closing(sqlite3.connect(BUNDLED.resolve().as_uri() + '?immutable=1&mode=ro', uri=True)) as db:
            db.execute('PRAGMA automatic_index=OFF')
            queries = statements()
            self.assertEqual(set(queries), {'SEARCH_ALIASES','SEARCH_CARDS'})
            for sql in queries.values():
                plan = [row[3] for row in db.execute('EXPLAIN QUERY PLAN ' + sql)]
                loops = [s for s in plan if s.startswith(('SCAN ', 'SEARCH '))]
                self.assertEqual(len(loops), 1, plan)


if __name__ == '__main__':
    unittest.main()
