"""Read-only, targeted startup information for the native agent route."""
import json
import unittest
from unittest.mock import Mock, call

from copperbench import Workspace, NativeApiError

MANIFEST = 'src/main/resources/fabric.mod.json'
MAIN = 'src/main/java/dev/example/River.java'


class NativeEditBriefTest(unittest.TestCase):
    def setUp(self):
        self.ws = Workspace.__new__(Workspace)
        self.env = {'generator': {'id': 'fabric-1.21.1', 'minecraftVersion': '1.21.1'},
                    'execution': {'loader': 'fabric', 'testing': {'state': 'not_configured'}}}
        self.ws.get_workspace_environment = Mock(return_value={'data': self.env})
        self.files = {MANIFEST: {'content': json.dumps({'id': 'river', 'entrypoints': {'main': ['dev.example.River']}})},
                      'build.gradle': {'content': 'dependencies {\n  mappings loom.officialMojangMappings()\n}\n'},
                      MAIN: {'relativePath': MAIN, 'ownership': 'generated', 'editable': False,
                             'userCodeBlocks': ['mod init'], 'content': 'large Java source not needed in a brief'}}
        self.ws.read_file = Mock(side_effect=lambda path: {'data': self.files[path]})
        self.ws.query = Mock(side_effect=AssertionError('no inventory scan'))
        self.ws.command = Mock(side_effect=AssertionError('read-only'))

    def test_java_entrypoint_reads_only_named_files_and_returns_core_ownership(self):
        data = self.ws.native_edit_brief()
        self.assertEqual(('ready', MAIN, 'river', 'generated', False, ['mod init'], 'mappings loom.officialMojangMappings()'),
                         tuple(data[k] for k in ('status', 'main', 'modId', 'ownership', 'editable', 'userCodeBlocks', 'mappings')))
        self.assertEqual('.gradle/copperbench-agent', data['scratchDir'])
        self.assertNotIn('content', data)
        self.ws.get_workspace_environment.assert_called_once_with(field_contracts='summary')
        self.assertEqual([call(MANIFEST), call('build.gradle'), call(MAIN)], self.ws.read_file.call_args_list)

    def test_unrecognized_layouts_stop_without_inventing_a_source_path(self):
        self.env['execution']['loader'] = 'neoforge'
        brief = self.ws.native_edit_brief()
        self.assertEqual(('needs_discovery', '.gradle/copperbench-agent'), (brief['status'], brief['scratchDir']))
        self.ws.read_file.assert_not_called()
        self.env['execution']['loader'] = 'fabric'
        for main in ([], ['a.A', 'b.B'], ['a.A::init'], ['../Other'], [{'adapter': 'kotlin', 'value': 'dev.Object'}]):
            with self.subTest(main=main):
                self.files[MANIFEST]['content'] = json.dumps({'id': 'river', 'entrypoints': {'main': main}})
                self.ws.read_file.reset_mock()
                self.assertEqual('custom_entrypoints', self.ws.native_edit_brief()['reason'])
                self.ws.read_file.assert_called_once_with(MANIFEST)

    def test_an_existing_project_reports_where_and_against_what_its_tests_compile(self):
        self.env.update(workspaceKind='gradle_project', gradleProject={'modId': 'river', 'problems': []})
        self.env['execution']['testing'] = {'state': 'not_configured', 'sourceDirectory': 'src/copperbenchTest/java',
                                            'host': {'loaderVersion': '0.19.3', 'fabricApiVersion': '0.116.15+1.21.1'}}
        self.files[MAIN].update(ownership='manual', editable=True, userCodeBlocks=[])
        brief = self.ws.native_edit_brief()
        self.assertEqual(('ready', 'gradle_project', 'manual', True, 'src/copperbenchTest/java', '0.116.15+1.21.1'),
                         (brief['status'], brief['workspaceKind'], brief['ownership'], brief['editable'],
                          brief['gameTestSources'], brief['gameTestHost']['fabricApiVersion']))
        self.assertNotIn('ready', (self.env['execution'].update(loader='neoforge') or self.ws.native_edit_brief())['status'])
        problems = [{'code': 'GRADLE_PROJECT_VERSION_UNSUPPORTED', 'message': 'Minecraft 1.21.4 ...'}]
        self.env['gradleProject']['problems'] = problems
        self.ws.read_file.reset_mock()
        unsupported = self.ws.native_edit_brief()
        self.assertEqual(('needs_discovery', 'project_unsupported', problems),
                         (unsupported['status'], unsupported['reason'], unsupported['problems']))
        self.ws.read_file.assert_not_called()

    def test_a_mod_module_is_read_from_its_own_folder(self):
        self.env.update(workspaceKind='gradle_project', gradleProject={'modId': 'river', 'problems': []})
        self.env['execution'].update(module=':mod', testing={'state': 'not_configured', 'sourceDirectory': 'mod/src/copperbenchTest/java'})
        self.files = {'mod/' + path: dict(value, relativePath='mod/' + path) if 'relativePath' in value else value
                      for path, value in self.files.items()}
        brief = self.ws.native_edit_brief()
        self.assertEqual(('ready', ':mod', 'mod/' + MAIN), (brief['status'], brief['module'], brief['main']))
        self.assertEqual([call('mod/' + MANIFEST), call('mod/build.gradle'), call('mod/' + MAIN)], self.ws.read_file.call_args_list)

    def test_custom_mappings_and_missing_files_are_distinct_from_denied_reads(self):
        self.files['build.gradle']['content'] += 'mappings project.otherMappings\n'
        self.assertEqual('inspect_build_mappings', self.ws.native_edit_brief()['reason'])
        self.assertEqual([call(MANIFEST), call('build.gradle')], self.ws.read_file.call_args_list)
        self.ws.read_file.side_effect = NativeApiError('source is missing', 'WORKSPACE_SOURCE_IO')
        brief = self.ws.native_edit_brief()
        self.assertEqual(('needs_discovery', MANIFEST, 'WORKSPACE_SOURCE_IO', 'source is missing'),
                         tuple(brief[k] for k in ('status', 'path', 'reason', 'detail')))
        denied = NativeApiError('source access denied', 'WORKSPACE_SOURCE_PATH_INVALID')
        self.ws.read_file.side_effect = denied
        with self.assertRaises(NativeApiError) as exc:
            self.ws.native_edit_brief()
        self.assertIs(denied, exc.exception)
