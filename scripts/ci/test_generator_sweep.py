"""Generator selection and report parsing for the nightly compile sweep, using the log shapes Gradle and log4j print."""
import contextlib
import io
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import generator_sweep
import nightly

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


BUILT = [PREFIX + 'Workspace setup PASSED', PREFIX + 'Testing workspace build with mod elements PASSED']


class GeneratorSweepMatrixTest(unittest.TestCase):
    def catalog(self, *rows):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        path = Path(temp.name) / 'VersionTrackCatalog.java'
        path.write_text('\n'.join(rows), encoding='utf-8')
        return path

    def test_only_supported_generators_are_selected(self):
        catalog = self.catalog(
            'LoaderStatus a = new LoaderStatus(LoaderId.FABRIC, "fabric-26.3", LATEST_MINECRAFT, 25,',
            '    SupportStatus.SUPPORTED, "generator-fabric-26.3", "TRACK_SUPPORTED", "notes");',
            'LoaderStatus b = new LoaderStatus(LoaderId.NEOFORGE, "neoforge-26.1.2", "26.1.2", 25,',
            '    SupportStatus.UNAVAILABLE, "generator-26.1.x", RETIRED_REASON, "notes");',
            'LoaderStatus c = new LoaderStatus(LoaderId.NEOFORGE, "neoforge-27.1", "27.1", 25,',
            '    SupportStatus.PREVIEW, null, "TRACK_PREVIEW", "notes");')
        self.assertEqual(('fabric-26.3',), generator_sweep.supported_generators(catalog))

    def test_an_unreadable_catalog_entry_is_an_error_instead_of_a_smaller_matrix(self):
        supported = 'new LoaderStatus(LoaderId.FABRIC, "fabric-26.3", "26.3", 25, SupportStatus.SUPPORTED, null, "", "");'
        for rows in [(supported, 'new LoaderStatus(loader, id, version, 25, status, null, "", "");'),
                     (supported, supported), ()]:
            with self.assertRaises(ValueError):
                generator_sweep.supported_generators(self.catalog(*rows))

    def test_every_product_generator_is_bundled_and_becomes_a_nightly_gate(self):
        generators = generator_sweep.supported_generators()
        plugins = generator_sweep.CATALOG.parents[6] / 'plugins'
        for generator in generators:
            self.assertEqual(1, len(list(plugins.glob(f'*/{generator}/generator.yaml'))), generator)
        self.assertEqual([f'generator-sweep-{generator}' for generator in generators],
                         list(nightly.SCOPES['generator-sweep']))

    def test_matrix_sets_the_job_outputs_the_workflow_reads(self):
        with tempfile.TemporaryDirectory() as temp:
            output = Path(temp) / 'output'
            with patch.dict(os.environ, {'GITHUB_OUTPUT': str(output)}), contextlib.redirect_stdout(io.StringIO()):
                generator_sweep.matrix()
            outputs = dict(line.split('=', 1) for line in output.read_text(encoding='utf-8').splitlines())
            self.assertEqual({'generators', 'report_only'}, set(outputs))
            self.assertEqual(list(generator_sweep.supported_generators()), json.loads(outputs['generators']))
            self.assertEqual(sorted(generator_sweep.REPORT_ONLY), sorted(json.loads(outputs['report_only'])))

    def test_report_only_names_only_supported_generators(self):
        # A retired or misspelled entry would silently stop meaning anything.
        self.assertLessEqual(generator_sweep.REPORT_ONLY, set(generator_sweep.supported_generators()))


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
            (results / 'sweep.log').write_text('\n'.join(BUILT), encoding='utf-8')
            (results / 'sweep.json').write_text(json.dumps({'status': 'passed', 'exitCode': 0}), encoding='utf-8')
            with patch.dict(os.environ, {'GITHUB_STEP_SUMMARY': ''}), contextlib.redirect_stdout(io.StringIO()):
                summary = generator_sweep.report('fabric-1.21.1', results, temp / 'copy')
            self.assertFalse(summary['sweepFailed'])
            self.assertFalse(summary['passedWithoutBuild'])
            self.assertFalse((temp / 'copy').exists())

    def test_passed_receipt_without_a_workspace_build_is_a_failure(self):
        # An id GeneratorsTest does not know yields no dynamic test, and Gradle still reports success.
        with tempfile.TemporaryDirectory() as temp:
            results = Path(temp)
            (results / 'sweep.log').write_text(BUILT[0] + '\nBUILD SUCCESSFUL in 1m\n', encoding='utf-8')
            (results / 'sweep.json').write_text(json.dumps({'status': 'passed', 'exitCode': 0}), encoding='utf-8')
            arguments = ['generator_sweep.py', 'report', '--generator', 'fabric-99', '--results', temp]
            output = io.StringIO()
            with patch.dict(os.environ, {'GITHUB_STEP_SUMMARY': ''}), patch('sys.argv', arguments), \
                    contextlib.redirect_stdout(output):
                self.assertEqual(1, generator_sweep.main())
            self.assertIn('no generated workspace was built', output.getvalue())
            self.assertIn('fabric-99 (failed)', output.getvalue())

    def test_missing_receipt_is_reported_as_failure(self):
        with tempfile.TemporaryDirectory() as temp:
            with patch.dict(os.environ, {'GITHUB_STEP_SUMMARY': ''}), contextlib.redirect_stdout(io.StringIO()):
                summary = generator_sweep.report('neoforge-1.20.1', Path(temp), None)
            self.assertTrue(summary['sweepFailed'])
            self.assertFalse(summary['passedWithoutBuild'])
            self.assertEqual([], summary['phases'])


if __name__ == '__main__':
    unittest.main()
