"""Offline regression tests for the guide compiler. Uses disposable manuals only."""
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import build


class ManualTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        doc = Path(temp.name)
        self.path = doc / "objects/test.json"
        self.path.parent.mkdir()
        m = patch.object(build, "DOC", doc)
        m.start()
        self.addCleanup(m.stop)

    def compile(self, answer, question="你叫什么名字", speech=None):
        clip = dict(id="name", answer=answer, questions=[question])
        if speech is not None:
            clip["speech"] = speech
        obj = dict(object="蜂鸟", sources=["docs/design/hummingbird-companion.md"],
                   instructions="名称说明", clips=[clip])
        self.path.write_text(json.dumps(obj), encoding="utf8")
        return build.compile_material()

    def test_name_is_not_a_filler(self):
        self.compile("我叫啾啾。")
        for answer in ("啾啾！我来啦", "我来啦，啾啾！", "看这里啾啾再点一下"):
            with self.assertRaises(ValueError):
                self.compile(answer)
        with self.assertRaises(ValueError):
            self.compile("我来啦！", speech="啾啾，我来啦！")

    def test_only_spoken_text_changes_audio_identity(self):
        rows, first = self.compile("我叫啾啾。")
        other, second = self.compile("我叫啾啾。", "你的名字是什么")
        self.assertNotEqual(rows, other)
        self.assertEqual(first, second)
        _, third = self.compile("我叫啾啾。", speech="我是啾啾！")
        self.assertNotEqual(first["name"]["fingerprint"], third["name"]["fingerprint"])


if __name__ == "__main__":
    unittest.main()
