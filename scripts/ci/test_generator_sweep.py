"""Report parsing for the nightly generator compile sweep, using the log shapes Gradle and log4j print."""
import contextlib
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import generator_sweep

ROOT = 'C:\\Temp\\mcreator_test_workspace42'
PREFIX = 'GeneratorsTest > testGenerators() > Test generator: fabric-1.21.1 [external] > fabric-1.21.1 - '
ERROR = ROOT + '\\src\\main\\java\\net\\mcreator\\test_mod\\block\\Exampleblock1Block.java:165: error: '
LOG = [
    PREFIX + 'Workspace setup PASSED',
    PREFIX + 'Testing workspace build with mod elements STANDARD_OUT',
    '    \x1b[37m2026-12-02-19:54:28\x1b[m \x1b[1;31m[Test worker/ERROR]\x1b[m Gradle build failed with log:',
    '    ' + ERROR + 'method does not override or implement a method from a supertype',
    '    \t@Override',
    '    \t^',
    '    ' + ROOT + '\\src\\main\\java\\net\\mcreator\\test_mod\\item\\Ruby.java:12: error: cannot find symbol',
    '        return Items.RUBY;',
    '                    ^',
    '      symbol:   variable RUBY',
    '      location: class Items',
    '    \x1b[37m2026-12-02-19:54:29\x1b[m \x1b[32m[Test worker/INFO]\x1b[m unrelated record',
    '    2 errors',
    PREFIX + 'Testing workspace build with mod elements FAILED',
    '    java.lang.IllegalStateException: build failed',
    '  ' + ERROR + 'method does not override or implement a method from a supertype',
    '  \t@Override',
    PREFIX + 'Testing server run SKIPPED',
    '    2026-12-02-19:54:30 [Test worker/INFO] [Generator Test] [fabric-1.21.1] Kept workspace ' + ROOT,
    PREFIX + 'Stop Gradle and close workspace PASSED',
    '> Task :test FAILED',
]


class GeneratorSweepReportTest(unittest.TestCase):
    def test_phases_keep_test_order_and_ignore_gradle_task_lines(self):
        phases = generator_sweep.parse_phases(generator_sweep.ANSI.sub('', '\n'.join(LOG)).splitlines())
        self.assertEqual([('fabric-1.21.1 - Workspace setup', 'passed'),
                          ('fabric-1.21.1 - Testing workspace build with mod elements', 'failed'),
                          ('fabric-1.21.1 - Testing server run', 'skipped'),
                          ('fabric-1.21.1 - Stop Gradle and close workspace', 'passed')],
                         [(row['phase'], row['status']) for row in phases])

    def test_javac_errors_are_deduplicated_with_their_excerpt(self):
        errors = generator_sweep.parse_javac_errors(generator_sweep.ANSI.sub('', '\n'.join(LOG)).splitlines())
        self.assertEqual(['method does not override or implement a method from a supertype', 'cannot find symbol'],
                         [error['message'] for error in errors])
        self.assertEqual(165, errors[0]['line'])
        self.assertTrue(errors[0]['file'].endswith('/block/Exampleblock1Block.java'))
        self.assertEqual(['        return Items.RUBY;', '                    ^', '      symbol:   variable RUBY',
                          '      location: class Items'], errors[1]['excerpt'][1:])

    def test_chinese_locale_errors_are_counted(self):
        lines = ['D:\\w\\A.java:3: 错误: 找不到符号', '  符号:   变量 x', '1 个错误']
        errors = generator_sweep.parse_javac_errors(lines)
        self.assertEqual([('D:/w/A.java', 3, '找不到符号')],
                         [(error['file'], error['line'], error['message']) for error in errors])
        self.assertEqual(['  符号:   变量 x'], errors[0]['excerpt'][1:])

    def test_failed_sweep_copies_sources_but_not_caches_or_build_outputs(self):
        with tempfile.TemporaryDirectory() as temp:
            temp = Path(temp)
            workspace = temp / 'workspace'
            for relative in ['src/main/java/A.java', 'elements/a.mod.json', 'build.gradle', 'build/libs/a.jar',
                             '.gradle/loom-cache/minecraft.jar', 'run/logs/latest.log']:
                (workspace / relative).parent.mkdir(parents=True, exist_ok=True)
                (workspace / relative).write_text('x', encoding='utf-8')
            results = temp / 'results'
            results.mkdir()
            log = [line.replace(ROOT, str(workspace)) for line in LOG]
            (results / 'sweep.log').write_text('\n'.join(log), encoding='utf-8')
            (results / 'sweep.json').write_text(json.dumps({'status': 'failed', 'exitCode': 1}), encoding='utf-8')
            summary_file = temp / 'summary.md'
            with patch.dict(os.environ, {'GITHUB_STEP_SUMMARY': str(summary_file)}), \
                    contextlib.redirect_stdout(io.StringIO()):
                summary = generator_sweep.report('fabric-1.21.1', results, temp / 'copy')
            self.assertTrue(summary['sweepFailed'])
            self.assertEqual(2, summary['javacErrors'])
            self.assertEqual(str(workspace), summary['keptWorkspace'])
            copied = sorted(path.relative_to(temp / 'copy').as_posix()
                            for path in (temp / 'copy').rglob('*') if path.is_file())
            self.assertEqual(['build.gradle', 'elements/a.mod.json', 'src/main/java/A.java'], copied)
            self.assertIn('2 distinct javac errors', (results / 'javac-errors.txt').read_text(encoding='utf-8'))
            markdown = summary_file.read_text(encoding='utf-8')
            self.assertIn('fabric-1.21.1 (failed)', markdown)
            self.assertIn('Exampleblock1Block.java:165: method does not override', markdown)

    def test_passed_sweep_copies_nothing(self):
        with tempfile.TemporaryDirectory() as temp:
            temp = Path(temp)
            results = temp / 'results'
            results.mkdir()
            (results / 'sweep.log').write_text(PREFIX + 'Workspace setup PASSED\n', encoding='utf-8')
            (results / 'sweep.json').write_text(json.dumps({'status': 'passed', 'exitCode': 0}), encoding='utf-8')
            with patch.dict(os.environ, {'GITHUB_STEP_SUMMARY': ''}), contextlib.redirect_stdout(io.StringIO()):
                summary = generator_sweep.report('fabric-1.21.1', results, temp / 'copy')
            self.assertFalse(summary['sweepFailed'])
            self.assertFalse((temp / 'copy').exists())

    def test_missing_receipt_is_reported_as_failure(self):
        with tempfile.TemporaryDirectory() as temp:
            with patch.dict(os.environ, {'GITHUB_STEP_SUMMARY': ''}), contextlib.redirect_stdout(io.StringIO()):
                summary = generator_sweep.report('neoforge-1.20.1', Path(temp), None)
            self.assertTrue(summary['sweepFailed'])
            self.assertEqual([], summary['phases'])


if __name__ == '__main__':
    unittest.main()
