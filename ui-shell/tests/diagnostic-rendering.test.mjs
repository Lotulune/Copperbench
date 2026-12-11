import assert from 'node:assert/strict';
import test from 'node:test';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const loader = await createServer({
  configFile: false, root: fileURLToPath(new URL('../', import.meta.url)),
  server: { middlewareMode: true, hmr: false, watch: null }, appType: 'custom',
  optimizeDeps: { noDiscovery: true }
});
let i18n;
try { i18n = await loader.ssrLoadModule('/src/i18n/index.ts'); }
finally { await loader.close(); }
const fixtures = JSON.parse(readFileSync(new URL('../../sdk/tests/diagnostic-rendering.json', import.meta.url), 'utf8'));

test('UI uses the same literal Core messages as the SDKs without changing evidence', () => {
  for (const fixture of fixtures.cases) {
    const before = structuredClone(fixture.message);
    assert.equal(i18n.t(fixture.message, fixtures.code), fixture.expected, fixture.name);
    assert.deepEqual(fixture.message, before);
  }
  const inherited = Object.create({ hidden: 'must not render' });
  inherited.value = Number.POSITIVE_INFINITY;
  assert.equal(i18n.formatTemplate('{hidden}|{value}', inherited), '{hidden}|{value}');
});

test('locale switches rerender the same raw diagnostic', async () => {
  globalThis.window = { localStorage: { setItem() {} }, alert(message) { throw new Error(message); } };
  const message = { key: 'diagnostic.field_contract_invalid', fallback: '{field}: {reason}',
    args: { field: '/commands/0', reason: 'Expected text.' } };
  const original = structuredClone(message);
  const savedFailure = i18n.diagnosticMessages([{ code: 'FIELD_TYPE_INVALID', message }], 'fallback');
  // No browser storage or host bridge is needed for the in-memory locale state.
  await i18n.setUiLocale('zh');
  const chinese = i18n.t(message);
  assert.equal(i18n.renderUiMessage(savedFailure), chinese);
  await i18n.setUiLocale('en');
  const english = i18n.t(message);
  assert.equal(i18n.renderUiMessage(savedFailure), english);
  assert.equal(savedFailure.diagnostics[0].message, message);
  assert.ok(chinese.includes('/commands/0'));
  assert.ok(english.includes('/commands/0'));
  assert.ok(chinese.includes('Expected text.'));
  assert.ok(english.includes('Expected text.'));
  assert.notEqual(chinese, english);
  assert.deepEqual(message, original);
  await i18n.setUiLocale('zh');
  delete globalThis.window;
});

test('a failed task names its element, template and cause in both languages', async () => {
  globalThis.window = { localStorage: { setItem() {} }, alert(message) { throw new Error(message); } };
  const cause = 'The following has evaluated to null or missing: ==> armor.helmetPiglinNeutral {cause}';
  const args = { backend: 'Fabric 1.21.1', task: 'generate', elementName: 'ruby_armor', elementType: 'armor',
    template: 'armor/piglinai_mixin.java.ftl', templateLine: 30, exitCode: 1, cause };
  const cases = [
    ['diagnostic.element_template_failed', 'Could not generate {elementType} "{elementName}": template {template} failed. {cause}',
      `无法生成盔甲“ruby_armor”：模板 armor/piglinai_mixin.java.ftl 出错。${cause}`,
      `Could not generate Armor "ruby_armor": template armor/piglinai_mixin.java.ftl failed. ${cause}`],
    ['diagnostic.element_generation_failed', 'Could not generate {elementType} "{elementName}": {cause}',
      `无法生成盔甲“ruby_armor”：${cause}`, `Could not generate Armor "ruby_armor": ${cause}`],
    ['diagnostic.generator_template_failed', 'Generator template {template} failed: {cause}',
      `生成器模板 armor/piglinai_mixin.java.ftl 出错：${cause}`, `Generator template armor/piglinai_mixin.java.ftl failed: ${cause}`],
    ['diagnostic.generator_preparation_failed_because', 'Generator preparation failed: {cause}',
      `生成器准备失败：${cause}`, `Generator preparation failed: ${cause}`],
    ['diagnostic.workspace_task_failed_because', 'The {backend} {task} task failed: {cause}',
      `Fabric 1.21.1 的 generate 任务失败：${cause}`, `The Fabric 1.21.1 generate task failed: ${cause}`],
    ['diagnostic.workspace_process_start_failed_because', 'The {backend} {task} task could not start its Gradle process: {cause}',
      `Fabric 1.21.1 的 generate 任务无法启动 Gradle 进程：${cause}`,
      `The Fabric 1.21.1 generate task could not start its Gradle process: ${cause}`],
    ['diagnostic.task_process_exited_because', 'The {backend} {task} task exited with code {exitCode}: {cause}',
      `Fabric 1.21.1 的 generate 任务以退出码 1 结束：${cause}`, `The Fabric 1.21.1 generate task exited with code 1: ${cause}`],
    ['diagnostic.gametest_build_failed_because', 'The tested mod could not be built: {cause}',
      `被测模组构建失败：${cause}`, `The tested mod could not be built: ${cause}`]
  ];
  for (const [key, fallback, chinese, english] of cases) {
    const message = { key, fallback, args };
    const original = structuredClone(message);
    await i18n.setUiLocale('zh');
    assert.equal(i18n.t(message), chinese, key);
    await i18n.setUiLocale('en');
    assert.equal(i18n.t(message), english, key);
    assert.deepEqual(message, original);
  }
  // A type the UI has no name for, for example from a plugin, keeps its ID.
  const plugin = { key: cases[1][0], fallback: cases[1][1], args: { ...args, elementType: 'plugin_machine', cause: 'x' } };
  assert.equal(i18n.t(plugin), 'Could not generate plugin_machine "ruby_armor": x');
  await i18n.setUiLocale('zh');
  assert.equal(i18n.t(plugin), '无法生成plugin_machine“ruby_armor”：x');
  delete globalThis.window;
});
