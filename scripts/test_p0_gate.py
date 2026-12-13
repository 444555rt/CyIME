"""Tests for scripts/p0_gate.py with a fake adb/gradle and a throwaway git repo.
Run: python scripts/test_p0_gate.py
No build, device or network access.
"""
import importlib.util
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest import mock

spec = importlib.util.spec_from_file_location('p0_gate', Path(__file__).with_name('p0_gate.py'))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)

EDIT = ('<node index="0" text="{text}" class="android.widget.EditText" package="com.cyletix.cyime" '
        'bounds="[100,200][900,280]" />')


class FakeRunner:
    def __init__(self, root, typed='你好', shown=True, crash='', unit_ok=True):
        self.root, self.typed, self.shown, self.crash, self.unit_ok = root, typed, shown, crash, unit_ok
        self.calls = []
        self.dumps = 0

    def run(self, args, timeout=600, check=True, cwd=None):
        args = [str(a) for a in args]
        self.calls.append(args)
        out = ''
        if args[0] == 'git':
            out = subprocess.run(args, cwd=self.root, capture_output=True, text=True, check=True).stdout
        elif args[0] == 'adb' and args[1] == 'devices':
            out = 'List of devices attached\nTABLET\tdevice\n'
        elif args[0] == 'adb' and 'shell' in args:
            cmd = args[args.index('shell') + 1:]
            if cmd[:2] == ['settings', 'get']:
                out = 'other.ime/.Service\n'
            elif cmd[:2] == ['ime', 'list']:
                out = 'other.ime/.Service\ncom.cyletix.cyime/com.kingzcheung.xime.service.XimeInputMethodService\n'
            elif cmd[0] == 'cat':
                self.dumps += 1
                out = '<hierarchy>' + EDIT.format(text=self.typed if self.dumps > 1 else '') + '</hierarchy>'
            elif cmd[:2] == ['dumpsys', 'input_method']:
                out = 'mInputShown=true' if self.shown else 'mInputShown=false'
            elif cmd[0] == 'pidof':
                out = '1234\n'
            elif cmd[0] == 'logcat':
                out = self.crash
        elif any('testDebugUnitTest' in a for a in args) and not self.unit_ok:
            raise m.GateError('2 tests failed')
        return subprocess.CompletedProcess(args, 0, out, '')


class GateTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(); self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / 'scripts').mkdir()
        (self.root / 'scripts/p0_tests.txt').write_text('# x\ncom.example.ZeroWidthTest\n', encoding='utf-8')
        (self.root / '.gitignore').write_text('/app/build/\n/out/\n')
        for args in (['init', '-q'], ['config', 'user.email', 't@example.invalid'], ['config', 'user.name', 't'],
                     ['add', '.'], ['commit', '-qm', 'fixture']):
            subprocess.run(['git', *args], cwd=self.root, check=True, capture_output=True)
        self.apk = self.root / 'out/app-release.apk'
        self.apk.parent.mkdir()
        self.apk.write_bytes(b'APK')
        self.commit = subprocess.run(['git', 'rev-parse', 'HEAD'], cwd=self.root, capture_output=True,
                                     text=True, check=True).stdout.strip()

    def gate(self, runner, serial='TABLET'):
        return m.Gate(self.root, serial, [self.apk], runner=runner, log=lambda *_: None)

    def run_gate(self, runner, serial='TABLET'):
        with mock.patch.object(m.time, 'sleep', lambda *_: None):
            return self.gate(runner, serial).run()

    def test_everything_passes_and_the_receipt_lets_this_apk_publish(self):
        runner = FakeRunner(self.root)
        receipt = self.run_gate(runner)
        self.assertTrue(receipt['passed'], receipt['steps'])
        artifact = dict(path=str(self.apk), sha256=m.digest(self.apk))
        m.check_receipt(self.root, self.commit, [artifact])
        with self.assertRaisesRegex(m.GateError, '冒烟'):
            m.check_receipt(self.root, self.commit, [dict(path='other.apk', sha256='0' * 64)])
        # Another commit has no receipt; a receipt edited to claim this commit for another is refused.
        with self.assertRaisesRegex(m.GateError, '没有 P0 门禁回执'):
            m.check_receipt(self.root, 'f' * 40, [artifact])
        receipt_file = m.receipt_path(self.root, self.commit)
        receipt_file.write_text(receipt_file.read_text(encoding='utf-8').replace(self.commit, 'f' * 40), encoding='utf-8')
        with self.assertRaisesRegex(m.GateError, '不是这个提交'):
            m.check_receipt(self.root, self.commit, [artifact])
        # The original input method is put back.
        self.assertIn(['adb', '-s', 'TABLET', 'shell', 'ime', 'set', 'other.ime/.Service'], runner.calls)
        # Never uninstalls, clears data, rotates or downgrades.
        flat = [' '.join(c) for c in runner.calls]
        for forbidden in ('uninstall', 'pm clear', 'user_rotation', 'monkey', 'install -r -d'):
            self.assertFalse(any(forbidden in c for c in flat), forbidden)

    def test_raw_letters_in_the_field_are_not_typing(self):
        receipt = self.run_gate(FakeRunner(self.root, typed='nihao '))
        self.assertFalse(receipt['passed'])
        self.assertEqual(receipt['steps']['smoke']['status'], 'failed')
        self.assertEqual(receipt['apks'], {})
        with self.assertRaisesRegex(m.GateError, 'P0 门禁没过：smoke'):
            m.check_receipt(self.root, self.commit, [dict(path=str(self.apk), sha256=m.digest(self.apk))])

    def test_keyboard_not_shown_or_crash_fails(self):
        self.assertFalse(self.run_gate(FakeRunner(self.root, shown=False))['passed'])
        crash = 'E AndroidRuntime: Process: com.cyletix.cyime, PID: 1234\n'
        self.assertFalse(self.run_gate(FakeRunner(self.root, crash=crash))['passed'])

    def test_failed_unit_tests_fail_the_gate(self):
        receipt = self.run_gate(FakeRunner(self.root, unit_ok=False))
        self.assertFalse(receipt['passed'])
        self.assertEqual(receipt['steps']['unit']['status'], 'failed')

    def test_forbidden_device_is_never_touched(self):
        runner = FakeRunner(self.root)
        with mock.patch.dict(os.environ, {'CYIME_P0_FORBIDDEN_SERIALS': 'PHONE'}):
            receipt = self.run_gate(runner, serial='PHONE')
        self.assertFalse(receipt['passed'])
        self.assertFalse(any(c[:3] == ['adb', '-s', 'PHONE'] for c in runner.calls))

    def test_uncommitted_changes_get_no_receipt(self):
        (self.root / 'scripts/p0_tests.txt').write_text('changed\n', encoding='utf-8')
        with self.assertRaisesRegex(m.GateError, '没提交'):
            self.run_gate(FakeRunner(self.root))
        self.assertFalse(m.receipt_path(self.root, self.commit).exists())


if __name__ == '__main__':
    unittest.main()
