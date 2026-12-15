"""Tests for scripts/learning_gate.py on a throwaway tree.
Run: python scripts/test_learning_gate.py
No build, device or network access.
"""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location('learning_gate', Path(__file__).with_name('learning_gate.py'))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)

SHA = 'a' * 64


class LearningGateTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / 'scripts').mkdir()
        patch = self.root / 'app/src/main/jni/cmake/RimeDictionary.patch'
        patch.parent.mkdir(parents=True)
        patch.write_text('rule 1\n', encoding='utf-8')
        self.patch = patch
        self.corpus = self.root / 'corpus.json'
        self.cases = [{'id': f'c{i}', 'text': f'句子{i}'} for i in range(400)]
        self.corpus.write_text(json.dumps({'cases': self.cases}, ensure_ascii=False), encoding='utf-8')

    def replay(self, name, wrong=(), second=()):
        path = self.root / name
        with path.open('w', encoding='utf-8') as out:
            for case in self.cases:
                rank = None if case['id'] in wrong else 2 if case['id'] in second else 1
                out.write(json.dumps({'stage': 'key', 'id': case['id']}) + '\n')
                out.write(json.dumps({'stage': 'clause_settled', 'id': case['id'], 'target_prefix_rank': rank}) + '\n')
        return path

    def layouts(self, learned_wrong=(), learned_second=()):
        fresh = self.replay('fresh.jsonl', wrong={'c1', 'c2'})
        learned = self.replay('learned.jsonl', wrong=set(learned_wrong), second=set(learned_second))
        return {name: (fresh, learned) for name in m.REQUIRED_LAYOUTS}

    def score(self, **kwargs):
        return m.score(self.root, self.corpus, self.layouts(**kwargs), SHA, self.root / m.RECEIPT)

    def test_learning_that_keeps_the_first_choices_passes_and_is_checked_against_the_sources(self):
        receipt = self.score(learned_wrong={'c1'})
        self.assertTrue(receipt['passed'])
        self.assertEqual(receipt['layouts']['26键']['won'], ['句子2'])
        self.assertEqual(m.check(self.root)['fingerprint'], m.fingerprint(self.root))
        # CRLF from a Windows checkout is the same source; a changed rule is not.
        self.patch.write_bytes(b'rule 1\r\n')
        m.check(self.root)
        self.patch.write_text('rule 2\n', encoding='utf-8')
        with self.assertRaisesRegex(m.GateError, '重新回放'):
            m.check(self.root)

    def test_learning_that_loses_first_choices_fails(self):
        lost = {f'c{i}' for i in range(10, 10 + m.ALLOWED_LOST + 3)}
        receipt = self.score(learned_wrong={'c1', 'c2'} | lost)
        self.assertFalse(receipt['passed'])
        self.assertEqual(len(receipt['layouts']['14键']['lost']), m.ALLOWED_LOST + 3)
        with self.assertRaisesRegex(m.GateError, '学习把打字带差了'):
            m.check(self.root)

    def test_first_choices_pushed_to_second_place_show_in_the_score(self):
        receipt = self.score(learned_wrong={'c1', 'c2'}, learned_second={'c20', 'c21', 'c22'})
        row = receipt['layouts']['九键']
        self.assertEqual(row['learned']['first'], row['fresh']['first'] - 3)
        self.assertLess(row['learned']['score4'], row['fresh']['score4'])

    def test_a_missing_layout_receipt_or_user_dictionary_is_refused(self):
        with self.assertRaisesRegex(m.GateError, '没有学习回放回执'):
            m.check(self.root)
        layouts = self.layouts()
        del layouts['九键']
        with self.assertRaisesRegex(m.GateError, '缺布局'):
            m.score(self.root, self.corpus, layouts, SHA, self.root / m.RECEIPT)
        with self.assertRaisesRegex(m.GateError, '缺布局|没过'):
            m.check(self.root)
        with self.assertRaisesRegex(m.GateError, 'sha256'):
            m.score(self.root, self.corpus, self.layouts(), '', self.root / m.RECEIPT)

    def test_an_unfinished_replay_is_not_scored(self):
        layouts = self.layouts()
        short = self.root / 'short.jsonl'
        short.write_text(''.join(layouts['26键'][1].read_text(encoding='utf-8').splitlines(keepends=True)[:100]),
                         encoding='utf-8')
        layouts['26键'] = (layouts['26键'][0], short)
        with self.assertRaisesRegex(m.GateError, '没回放完'):
            m.score(self.root, self.corpus, layouts, SHA, self.root / m.RECEIPT)


if __name__ == '__main__':
    unittest.main()
