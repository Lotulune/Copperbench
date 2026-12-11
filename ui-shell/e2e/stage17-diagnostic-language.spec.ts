import { test, expect, type Page } from '@playwright/test';

async function expectWorkspaceRevision(page: Page, revision: number) {
  // The titlebar no longer renders revisions. Check the active UI bridge, not the fixture core.
  await expect.poll(() => page.evaluate(async () => {
    const modulePath = '/src/bridge/index.ts';
    const { coreBridge } = await import(modulePath);
    return coreBridge.getState().workbench?.workspace.revision;
  })).toBe(revision);
}

async function installFixture(page: Page, mode: 'saveFailure' | 'invalidJson' | 'sourceUnavailable' | 'sourceConflict' | 'failureCause' | 'repairStale' | 'invalidRevision', invalidRevision?: unknown) {
  await page.addInitScript(({ mode, invalidRevision }) => {
    const modulePath = '/src/mock/mockBridge.ts';
    const ready = import(modulePath).then(({ MockCoreBridge }) => {
      const core = new MockCoreBridge();
      core.loadScenario(mode === 'sourceUnavailable' || mode === 'sourceConflict' || mode === 'failureCause' ? 'compile-diagnostic' : mode === 'repairStale' ? 'generator-repair' : 'ready');
      return core;
    });
    window.copperbenchHost = {
      workspaceId: '11111111-1111-4111-8111-111111111111', onEvent() { return () => {}; },
      async invoke(raw) {
        const core = await ready, request = JSON.parse(raw);
        if (request.messageType === 'command') {
          const calls = JSON.parse(sessionStorage.getItem('diagnosticCommands') ?? '[]');
          sessionStorage.setItem('diagnosticCommands', JSON.stringify([...calls, request.operation]));
          const revisions = JSON.parse(sessionStorage.getItem('diagnosticRevisions') ?? '[]');
          sessionStorage.setItem('diagnosticRevisions', JSON.stringify([...revisions, request.expectedRevision]));
        }
        if (request.operation === 'update_mod_element' && (mode === 'saveFailure' || mode === 'invalidRevision')) {
          return JSON.stringify({ messageType: 'command_result', schemaVersion: '1.0', requestId: request.requestId,
            workspaceId: request.workspaceId, operation: request.operation, status: 'rejected',
            newRevision: mode === 'invalidRevision' ? invalidRevision : request.expectedRevision,
            task: null, data: null, conflict: null, denial: null, diagnostics: [{ code: 'FIELD_FIXTURE', severity: 'error',
              recoverable: true, path: null, actions: [], message: { key: 'diagnostic.field_contract_invalid',
                fallback: '{field}: {reason}', args: { field: 'user_field', reason: 'Raw reason 中文' } } }] });
        }
        const result = request.messageType === 'handshake' ? await core.negotiateHandshake(request)
          : request.messageType === 'command' ? await core.sendCommand(request) : await core.sendQuery(request);
        if (request.operation === 'get_workbench') {
          result.data.activeTasks = [];
          result.data.recentTasks = Object.values(core.getState().tasks);
        }
        if (mode === 'invalidJson' && request.operation === 'get_mod_element_editor') {
          result.data.sections[0].fields = [...result.data.sections[0].fields.filter((field: { path: string }) => field.path !== '/fields/customJson'), { path: '/fields/customJson', label: { key: 'extension.custom_json', fallback: 'Custom JSON' },
            control: 'json', value: { user: '中文' }, readOnly: false, required: false, options: [], diagnostics: [] }];
        }
        if (request.operation === 'get_task') {
          if (mode === 'sourceConflict') {
            for (const diagnostic of result.data.diagnostics) {
              const relative = diagnostic.path.replace(/^\//, '');
              diagnostic.code = 'GENERATION_SOURCE_CONFLICT';
              diagnostic.message = { key: 'diagnostic.generation_source_conflict_at',
                fallback: 'Source conflict at {displaySourcePath}. Review the file and its ownership before generating again.',
                args: { displaySourcePath: relative, sourcePath: relative, reasonCode: 'SOURCE_CHANGED' } };
              diagnostic.actions = [{ id: 'open_conflict_source', kind: 'open_source', target: diagnostic.path,
                label: { key: 'action.open_conflict_source', fallback: 'View source' } },
                ...diagnostic.actions.filter((action: { kind: string }) => action.kind === 'open_logs')];
            }
            if (request.payload.sourcePath)
              sessionStorage.setItem('sourceReads', String(Number(sessionStorage.getItem('sourceReads') ?? 0) + 1));
          }
          if (mode === 'failureCause') {
            result.data.diagnostics = [{ code: 'GENERATOR_SOURCE_PREPARATION_FAILED', severity: 'error', recoverable: true,
              path: null, elementId: '22222222-2222-4222-8222-222222222221',
              message: { key: 'diagnostic.element_template_failed',
                fallback: 'Could not generate {elementType} "{elementName}": template {template} failed. {cause}',
                args: { backend: 'Fabric 1.21.1', task: 'generate', elementName: 'copper_lamp', elementType: 'block',
                  template: 'block/block.java.ftl', templateLine: 88, reason: 'Generator source preparation failed. Inspect the task log before retrying.',
                  cause: 'The following has evaluated to null or missing: ==> data.soundOnStep [in template "block/block.java.ftl" at line 88, column 21] '
                    + 'x'.repeat(400) } },
              actions: [{ id: 'locate_element', kind: 'open_field', target: null, label: { key: 'action.open_element', fallback: 'Open element' } },
                { id: 'open_logs', kind: 'open_logs', target: 'failure', label: { key: 'action.open_logs', fallback: 'View logs' } }] }];
          }
          if (mode === 'sourceUnavailable' && request.payload.sourcePath) {
            sessionStorage.setItem('sourceReads', String(Number(sessionStorage.getItem('sourceReads') ?? 0) + 1));
            result.data.source = null;
          }
          if (mode === 'repairStale') for (const diagnostic of result.data.diagnostics) {
            for (const action of diagnostic.actions) if (action.kind === 'preview_repair') action.payload.expectedRevision = 0;
          }
        }
        return JSON.stringify(result);
      }
    };
  }, { mode, invalidRevision });
}

test('failed field save retains its draft and raw diagnostic arguments across languages', async ({ page }, testInfo) => {
  await installFixture(page, 'saveFailure');
  await page.goto('/');
  await page.getByTestId('nav-elements').click();
  await page.locator('[data-element-id="22222222-2222-4222-8222-222222222221"]').first().click();
  const field = page.getByTestId('field-displayName');
  await field.fill('User draft 中文');
  await page.getByTestId('inspector-save-btn').click();
  await expect(page.getByTestId('validation-alert')).toContainText('user_field：Raw reason 中文');
  await page.getByTestId('ui-language-select').selectOption('en');
  await expect(page.getByTestId('validation-alert')).toContainText('Validation failed');
  await expect(page.getByTestId('validation-alert')).toContainText('user_field: Raw reason 中文');
  await expect(page.getByLabel('Hardness', { exact: false })).toHaveValue('2');
  await expect(field).toHaveValue('User draft 中文');
  await expect(page.getByTestId('element-change-preview')).toContainText('1 field');
  await expectWorkspaceRevision(page, 42);
  expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('diagnosticCommands') ?? '[]'))).toEqual(['update_mod_element']);
  for (const [width, height] of [[1280, 720], [1920, 1080]]) {
    await page.setViewportSize({ width, height });
    const alert = page.getByTestId('validation-alert');
    expect(await alert.evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true);
    await page.evaluate(() => new Promise<void>(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve()))));
    await page.screenshot({ path: testInfo.outputPath(`english-field-error-${width}.png`), animations: 'disabled' });
  }
});

for (const [name, revision] of [['missing', undefined], ['null', null], ['string', '43'], ['negative', -1], ['fractional', 1.5], ['unsafe', 9007199254740992]] as const) {
  test(`malformed ${name} command revision cannot corrupt workspace state`, async ({ page }) => {
    await installFixture(page, 'invalidRevision', revision);
    await page.goto('/');
    await page.getByTestId('nav-elements').click();
    await page.locator('[data-element-id="22222222-2222-4222-8222-222222222221"]').first().click();
    const field = page.getByTestId('field-displayName');
    const fieldPath = await field.locator('xpath=ancestor::*[@data-field-path][1]').getAttribute('data-field-path');
    const snapshot = () => page.evaluate(async path => {
      const modulePath = '/src/bridge/index.ts';
      const { coreBridge } = await import(modulePath);
      const state = coreBridge.getState();
      const editor = state.elementEditors['22222222-2222-4222-8222-222222222221'];
      return { revision: state.workbench?.workspace.revision,
        value: editor?.sections.flatMap(section => section.fields).find(field => field.path === path)?.value };
    }, fieldPath);
    const before = await snapshot();
    expect(before.revision).toBe(42);
    await field.fill('Preserved draft');
    await page.getByTestId('inspector-save-btn').click();
    const alert = page.getByTestId('validation-alert');
    await expect(alert).toContainText('保存结果待确认');
    await expect(alert).not.toContainText('草稿未保存。请修正下方字段');
    await expect(page.getByTestId('inspector-save-btn')).toBeDisabled();
    await page.getByTestId('ui-language-select').selectOption('en');
    await expect(alert).toContainText('Save result unknown');
    await expect(alert).not.toContainText('Your draft is unsaved. Correct the fields');
    await expect(field).toHaveValue('Preserved draft');
    expect(await snapshot()).toEqual(before);
    expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('diagnosticRevisions') ?? '[]'))).toEqual([42]);
    expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('diagnosticCommands') ?? '[]'))).toEqual(['update_mod_element']);
    await page.getByTestId('inspector-confirm-save-result').focus();
    await page.keyboard.press('Enter');
    await expect(page.getByTestId('inspector-confirm-save-result')).toHaveCount(0);
    await expect(page.getByTestId('inspector-save-btn')).toBeEnabled();
    await expect(field).toHaveValue('Preserved draft');
    expect(await snapshot()).toEqual(before);
    expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('diagnosticRevisions') ?? '[]'))).toEqual([42]);
    await page.getByTestId('inspector-save-btn').click();
    await expect(alert).toContainText('Save result unknown');
    await expect(page.getByTestId('inspector-save-btn')).toBeDisabled();
    await expect(field).toHaveValue('Preserved draft');
    expect(await snapshot()).toEqual(before);
    expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('diagnosticRevisions') ?? '[]'))).toEqual([42, 42]);
  });
}

test('invalid JSON remains editable and blocks save in either language', async ({ page }) => {
  await installFixture(page, 'invalidJson');
  await page.goto('/');
  await page.getByTestId('nav-elements').click();
  await page.locator('[data-element-id="22222222-2222-4222-8222-222222222221"]').first().click();
  const json = page.getByTestId('field-customJson');
  await json.fill('{ invalid 中文');
  await expect(page.getByTestId('validation-alert')).toContainText('JSON 字段格式无效');
  await page.getByTestId('ui-language-select').selectOption('en');
  await expect(page.getByTestId('validation-alert')).toContainText('Invalid JSON field');
  await expect(json).toHaveValue('{ invalid 中文');
  await expect(page.getByTestId('inspector-save-btn')).toBeDisabled();
  expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('diagnosticCommands') ?? '[]'))).toEqual([]);
});

test('English compiler diagnostics open source and locate the owning element', async ({ page }, testInfo) => {
  await page.goto('/');
  await page.getByTestId('scenario-switcher-trigger').click();
  await page.getByTestId('scenario-btn-compile-diagnostic').click();
  await page.getByTestId('open-failed-task-logs-btn').click();
  await page.getByTestId('task-diag-action-open_generated_source').click();
  const source = await page.getByTestId('task-source-content').innerText();
  await page.getByTestId('ui-language-select').selectOption('en');
  await expect(page.getByTestId('task-source-preview')).toHaveAttribute('aria-label', 'Source preview');
  await expect(page.getByTestId('task-source-content')).toHaveText(source);
  await expect(page.getByTestId('task-source-preview')).toContainText('CopperLampElement.java:42');
  for (const [width, height] of [[1280, 720], [1920, 1080]]) {
    await page.setViewportSize({ width, height });
    expect(await page.getByTestId('task-diagnostics').evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true);
    await page.evaluate(() => new Promise<void>(resolve => requestAnimationFrame(() => requestAnimationFrame(() => resolve()))));
    await page.screenshot({ path: testInfo.outputPath(`english-compiler-${width}.png`), animations: 'disabled' });
  }
  await page.getByTestId('task-diag-action-locate_compile_element').focus();
  await page.keyboard.press('Enter');
  await expect(page.getByTestId('field-displayName')).toHaveValue('Copper Lamp');
  await expect(page.getByTestId('field-name')).toHaveValue('copper_lamp');
});

test('a failed generation names its element, template and cause and opens the element', async ({ page }, testInfo) => {
  await installFixture(page, 'failureCause');
  await page.goto('/');
  await page.getByTestId('recent-tasks-button').click();
  const diagnostics = page.getByTestId('task-diagnostics');
  const cause = 'The following has evaluated to null or missing: ==> data.soundOnStep';
  await expect(page.getByTestId('task-diagnostic-GENERATOR_SOURCE_PREPARATION_FAILED'))
    .toContainText('无法生成方块“copper_lamp”：模板 block/block.java.ftl 出错。' + cause);
  await page.screenshot({ path: testInfo.outputPath('failure-cause-zh.png'), animations: 'disabled' });
  await page.getByTestId('ui-language-select').selectOption('en');
  await expect(diagnostics).toContainText('Could not generate Block "copper_lamp": template block/block.java.ftl failed. ' + cause);
  for (const [width, height] of [[1280, 720], [1920, 1080]]) {
    await page.setViewportSize({ width, height });
    expect(await diagnostics.evaluate(el => el.scrollWidth <= el.clientWidth + 1)).toBe(true);
    await page.screenshot({ path: testInfo.outputPath(`failure-cause-en-${width}.png`), animations: 'disabled' });
  }
  await page.getByTestId('task-diag-action-locate_element').click();
  await expect(page.getByTestId('field-name')).toHaveValue('copper_lamp');
});

test('generation conflict location opens its source through the existing task actions', async ({ page }, testInfo) => {
  await installFixture(page, 'sourceConflict');
  await page.goto('/');
  await page.getByTestId('recent-tasks-button').click();
  await expect(page.getByTestId('task-diagnostics')).toContainText('源码冲突');
  await page.getByTestId('ui-language-select').selectOption('en');
  await expect(page.getByTestId('task-diagnostics')).toContainText('Source conflict at');
  await page.getByTestId('task-diag-action-open_conflict_source').click();
  await expect(page.getByTestId('task-source-content')).toContainText('CopperLampElement');
  expect(await page.evaluate(() => sessionStorage.getItem('sourceReads'))).toBe('1');
  await page.screenshot({ path: testInfo.outputPath('generation-conflict-source.png') });
  await page.getByTestId('task-source-open-editor').click();
  await expect(page.getByTestId('source-workbench')).toContainText('CopperLampElement.java');
  await expect(page.getByTestId('task-drawer')).toBeHidden();
});

test('source preview failure changes language without another source request', async ({ page }) => {
  await installFixture(page, 'sourceUnavailable');
  await page.goto('/');
  await page.getByTestId('recent-tasks-button').click();
  await page.getByTestId('task-diag-action-open_generated_source').click();
  await expect(page.getByTestId('task-source-error')).toContainText('源码预览不可用');
  await page.getByTestId('ui-language-select').selectOption('en');
  await expect(page.getByTestId('task-source-error')).toContainText('Source preview is unavailable.');
  expect(await page.evaluate(() => sessionStorage.getItem('sourceReads'))).toBe('1');
});

test('stale repair remains blocked after changing language', async ({ page }) => {
  await installFixture(page, 'repairStale');
  await page.goto('/');
  await page.getByTestId('recent-tasks-button').click();
  await page.getByTestId('task-diag-action-preview_generator_repair').click();
  await expect(page.getByTestId('task-repair-error')).toContainText('旧');
  await page.getByTestId('ui-language-select').selectOption('en');
  await expect(page.getByTestId('task-repair-error')).toContainText('older workspace revision');
  await expect(page.getByTestId('task-repair-apply')).toHaveCount(0);
  expect(await page.evaluate(() => JSON.parse(sessionStorage.getItem('diagnosticCommands') ?? '[]'))).toEqual([]);
});

test('English datagen publication keeps explicit confirmation and keyboard cancellation', async ({ page }, testInfo) => {
  await page.goto('/');
  await page.getByTestId('ui-language-select').selectOption('en');
  await page.getByTestId('compact-run-menu').click();
  await page.getByRole('button', { name: 'Run staged data generation', exact: true }).click();
  await expect(page.getByRole('button', { name: 'View staged changes', exact: true })).toBeVisible({ timeout: 5000 });
  await page.getByRole('button', { name: 'View staged changes', exact: true }).click();
  await expect(page.getByTestId('datagen-preview')).toContainText('Staged changes: 1');
  await page.getByTestId('datagen-publish-btn').click();
  const dialog = page.getByTestId('datagen-publish-dialog');
  await expect(dialog).toHaveAccessibleName('Publish generated data');
  await expect(dialog).toContainText('recovery point');
  await expect(dialog).toContainText('Write 1 staged file to the workspace and create a recovery point.');
  await page.screenshot({ path: testInfo.outputPath('english-datagen-confirmation.png'), animations: 'disabled' });
  await page.keyboard.press('Escape');
  await expect(dialog).toHaveCount(0);
  await expect(page.getByTestId('datagen-preview')).toContainText('Staged changes: 1');
  await page.getByTestId('datagen-publish-btn').click();
  await page.getByTestId('datagen-confirm-publish').click();
  await expect(page.getByTestId('datagen-preview')).toContainText('Generated results published');
});
