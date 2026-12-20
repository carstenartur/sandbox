import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class InventoryTest(unittest.TestCase):
    def compare(self, before, after, renames=None, status=0):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            for phase, cases in [('before', before), ('after', after)]:
                (root / phase).mkdir()
                xml = ''.join(f'<testcase classname="C" name="{name}">{body}</testcase>'
                              for name, body in cases)
                (root / phase / 'tests.xml').write_text(f'<testsuite>{xml}</testsuite>')
            (root / 'map').write_text(json.dumps({'renames': renames or {}}))
            proc = subprocess.run([sys.executable, Path(__file__).with_name('compare_test_inventory.py'),
                                   '--baseline', 'before', '--migrated', 'after', '--mapping', 'map',
                                   '--output', 'result.json'], cwd=root, capture_output=True,
                                  env=dict(os.environ, GITHUB_STEP_SUMMARY='summary'))
            self.assertEqual(status, proc.returncode, proc.stderr)
            return (root / 'summary').read_text()

    def test_inventory(self):
        a = [('a[1]', '')]
        self.compare(a, a)
        self.compare(a, [('b', '')], {'C#a[1]': 'C#b'})
        self.compare(a * 2, a, status=1)
        self.compare(a, [('a[1]', '<skipped/>')], status=1)
        self.compare([], [], status=1)
        self.compare(a + [('b', '')], [('b', '')] * 2, {'C#a[1]': 'C#b'}, 1)
        report = self.compare([('x', '<error type="A"/>')], [('x', '<error type="B"/>')], status=1)
        self.assertIn('error:A', report)
        self.assertIn('error:B', report)
