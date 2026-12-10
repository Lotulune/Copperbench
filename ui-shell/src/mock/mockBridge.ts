import {
  UUID,
  Command,
  CommandResult,
  Query,
  QueryResult,
  CoreEvent,
  WorkbenchProjection,
  ModElementListProjection,
  ModElementEditorProjection,
  ModElementSummary,
  TaskSummary,
  PermissionProfile,
  ScenarioDefinition,
  CreateModElementPayload,
  UpdateModElementPayload,
  DeleteModElementPayload,
  CancelTaskPayload,
  RecoveryPoint,
  HistoryProjection,
  HistoryComparison,
  OperationApprovalListProjection,
  CreateRecoveryPointPayload,
  RestoreRecoveryPointPayload,
  ResolveOperationApprovalPayload,
  ExecuteLoaderMigrationPayload,
  ImportUpstreamWorkspacePayload,
  CreatePublishBatchPayload,
  PrepareResourcePackClientPayload,
  PreviewLoaderMigrationPayload,
  PreviewUpstreamImportPayload,
  VersionTracksProjection,
  NewWorkspaceGeneratorCatalog,
  CreateWorkspacePayload,
  CommandResultData,
  LoaderMigrationPreview,
  UpstreamImportPreview,
  MigrationReport,
  PublishBatch,
  PublishBatchListProjection,
  PublishBatchResultPayload,
  ClientLoadPreparation,
  InstalledPluginInventory,
  ElementCoverage,
  UpstreamToolCatalogProjection,
  Diagnostic,
  ProcedureEditorProjection,
  ProcedureIr,
  ProcedureNode,
  RegistryEntry,
  WorkspaceReferenceProjection,
  WorkspaceRegistriesProjection,
  WorkspacePlan,
  DatagenPreview,
  FieldChange,
  AssetImportPreview,
  AssetImportBatchPreview,
  AssetMovePreview
} from '../types/contract';
import {
  BridgeState,
  CoreBridge,
  HandshakeRequest,
  HandshakeResult
} from '../bridge/CoreBridge';
import { SCENARIOS } from './scenarios';
import { ASSET_FIXTURES } from './assetFixtures';
import { sourceFixtures, sourceHash, sourceIndexFixture } from './sourceFixtures';
import versionTracksData from '../../../ui-core/fixtures/v1.0/tracks/version-tracks.json';
import releaseNotesData from '../../../ui-core/fixtures/v1.0/release/release-notes.json';

export type { BridgeState };

type EventListener = (event: CoreEvent) => void;
type StateListener = (state: BridgeState) => void;

function generateUUID(): UUID {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    const v = c === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

/** Assets the browser preview has deleted; list_assets hides them until reload. */
const mockDeletedAssetIds = new Set<string>();

function mockAssetProjection() {
  const assets = ASSET_FIXTURES.map((asset) => {
    const safeUnused = asset.id.endsWith('7777');
    const unused = asset.category === 'animation' || safeUnused;
    const duplicateContent = asset.category === 'sound';
    const missingReference = asset.id.endsWith('3333');
    const warning = asset.validation === 'warning';
    const error = asset.validation === 'error';
    return {
      id: asset.id,
      relativePath: asset.path,
      sourceAvailable: asset.sourceAvailable === true,
      category: asset.category.toUpperCase() as 'MODEL' | 'TEXTURE' | 'ANIMATION' | 'LANGUAGE' | 'SOUND' | 'RESOURCE_PACK' | 'STRUCTURE',
      usage: asset.category === 'texture' ? /\/textures\/([^/]+)\//.exec(asset.path)?.[1] ?? 'other' : undefined,
      size: asset.sizeBytes,
      sha256: '0000000000000000000000000000000000000000000000000000000000000000',
      mediaType: asset.format === 'PNG' ? 'image/png' : asset.format === 'OGG' ? 'audio/ogg' : 'application/octet-stream',
      updatedAt: asset.updatedAt,
      health: {
        assetId: asset.id,
        relativePath: asset.path,
        status: error || missingReference ? 'ERROR' as const : warning || duplicateContent ? 'WARNING' as const : 'READY' as const,
        usageAssessed: ['model', 'texture', 'animation', 'sound'].includes(asset.category) && asset.format !== 'BBMODEL',
        unused,
        inboundCount: unused ? 0 : asset.references.length,
        outboundCount: 0,
        workspaceReferenceCount: 0,
        cleanupAssessed: safeUnused,
        safeUnused,
        duplicateContent,
        duplicatePaths: duplicateContent ? ['assets/coppertrails/sounds/archive/copper_chime.ogg'] : [],
        issueCodes: duplicateContent ? ['DUPLICATE_ASSET_CONTENT'] : missingReference ? ['MISSING_ASSET_REFERENCE'] : []
      }
    };
  });
  const missingSource = assets.find((asset) => asset.id.endsWith('3333'))!;
  return {
    schemaVersion: '1.0' as const,
    assets,
    references: [],
    diagnostics: [{
      code: 'MISSING_ASSET_REFERENCE',
      severity: 'error' as const,
      message: {
        key: 'diagnostic.asset_missing_reference',
        fallback: 'Asset {sourcePath} references missing asset {targetPath}.',
        args: {
          sourcePath: missingSource.relativePath,
          targetPath: 'assets/coppertrails/models/block/missing_lamp.json',
          detail: 'Referenced asset does not exist'
        }
      },
      path: `/assets/${missingSource.id}`,
      elementId: null,
      recoverable: true,
      actions: [{
        id: 'open_asset',
        label: { key: 'action.open_asset', fallback: 'Open asset', args: {} },
        kind: 'open_asset' as const,
        target: missingSource.id
      }]
    }],
    health: {
      totalAssets: assets.length,
      readyAssets: assets.filter((asset) => asset.health.status === 'READY').length,
      warningAssets: assets.filter((asset) => asset.health.status === 'WARNING').length,
      errorAssets: assets.filter((asset) => asset.health.status === 'ERROR').length,
      unusedAssets: assets.filter((asset) => asset.health.unused).length,
      safeUnusedAssets: assets.filter((asset) => asset.health.safeUnused).length,
      duplicateAssets: assets.filter((asset) => asset.health.duplicateContent).length,
      duplicateGroups: assets.some((asset) => asset.health.duplicateContent) ? 1 : 0,
      missingReferences: 1,
      invalidDocuments: 0,
      pathEscapes: 0
    }
  };
}

function initialMockRegistries(): Required<NonNullable<WorkspaceRegistriesProjection['registries']>> {
  return {
    sounds: [],
    variables: [
      {
        id: '7a4be662-5208-4cc7-8984-c08ae63a447a',
        kind: 'variable',
        name: 'player_energy',
        dataType: 'number',
        scope: 'player_persistent',
        support: { state: 'supported', reasonCode: 'REGISTRY_ENTRY_SUPPORTED' }
      }
    ],
    tags: [
      {
        id: '27489572-df19-4962-b19f-e764a355817d',
        kind: 'tag',
        name: 'forgeable_ores',
        namespace: 'copperbench',
        category: 'items',
        members: ['minecraft:iron_ore'],
        support: { state: 'supported', reasonCode: 'REGISTRY_ENTRY_SUPPORTED' }
      }
    ],
    languageKeys: [
      {
        id: '36e344a2-84c4-4d22-a41d-124c273f16f5',
        kind: 'language_key',
        key: 'item.copperbench.ruby',
        translations: { 'zh_cn': '红宝石', 'en_us': 'Ruby' },
        support: { state: 'supported', reasonCode: 'REGISTRY_ENTRY_SUPPORTED' }
      }
    ]
  };
}

export class MockCoreBridge implements CoreBridge {
  private previewSelection: { generatorId: string; destination: string } | null = null;
  public async sendPreview(workspaceId: string, request: import('../types/contract').PreviewRequest): Promise<import('../types/contract').PreviewResult> {
    const revision = this.state.workbench?.workspace.revision ?? 0;
    const response: import('../types/contract').PreviewResult = { contract: 'preview_targets', schemaVersion: '1',
      selectedVersion: '1', requestId: crypto.randomUUID(), workspaceId, status: 'succeeded', revision, diagnostics: [] };
    if (request.operation === 'opt_in') this.previewSelection = { generatorId: request.generatorId!, destination: request.workspaceFolderPath ?? '' };
    if (request.operation === 'revoke') this.previewSelection = null;
    const catalog = await this.sendQuery<NewWorkspaceGeneratorCatalog>({ messageType: 'query', schemaVersion: '1.0',
      requestId: crypto.randomUUID(), workspaceId, operation: 'list_new_workspace_generators', payload: {} });
    const existing = catalog.data?.generators ?? [];
    response.targets = ['fabric', 'neoforge'].map(loader => {
      const generatorId = `${loader}-26.3`;
      const selected = this.previewSelection?.generatorId === generatorId;
      return { generatorId, loader: loader as 'fabric' | 'neoforge', minecraftVersion: '26.3', trackId: 'latest_stable' as const,
        previewRequired: true, selected, destination: selected ? this.previewSelection!.destination : '', available: false,
        workspaceGeneratorName: generatorId, capabilities: { supportStage: 'registered' as const, environmentQualified: true,
          environmentEvidence: `fixture-${loader}-environment`,
          operations: ['create_workspace', 'update_workspace_file', 'validate_workspace', 'generate_workspace', 'build_workspace',
            'run_client', 'run_server', 'run_datagen', 'run_gametest', 'prepare_game_tests', 'export_workspace'].map(operation => ({
            operation, ready: false, available: false, reasonCode: 'PREVIEW_NATIVE_OPERATION_UNVERIFIED', evidence: '',
            accessReasonCode: selected ? 'PREVIEW_NATIVE_OPERATION_UNVERIFIED' : 'PREVIEW_OPT_IN_REQUIRED' })),
          elementTypes: ['item','block','recipe','function','code'].map(elementType => ({ elementType, supported: false,
            reasonCode: 'PREVIEW_ELEMENT_UNVERIFIED', fields: [] })) } };
    });
    response.targets.push(...existing.filter(target => target.loader !== 'resource_pack').map(target => ({
      ...target, trackId: target.minecraftVersion === '26.1.2' ? 'advanced' as const : target.minecraftVersion === '26.2' ? 'previous_stable' as const : target.trackId,
      previewRequired: false, selected: false, destination: '', capabilities: {} })));
    if (request.operation === 'command') {
      response.status = 'rejected';
      response.diagnostics = [{ code: 'PREVIEW_NATIVE_OPERATION_UNVERIFIED', severity: 'error',
        message: { key: 'diagnostic.preview_native_operation_unverified', fallback: 'Operation not verified' },
        path: null, recoverable: true, actions: [] }];
    }
    return response;
  }
  private taskAuthorizations: import('../types/contract').TaskAuthorization[] = [];
  private state: BridgeState = {
    currentScenarioId: 'ready',
    viewportState: 'ready',
    expectedUi: null,
    workbench: null,
    elements: [],
    elementEditors: {},
    tasks: {},
    taskLogs: {},
    taskDiagnostics: {},
    diagnostics: [],
    recoveryPoints: [],
    currentRecoveryPointId: null,
    historyComparison: null,
    operationApprovals: [],
    versionTracks: versionTracksData as unknown as VersionTracksProjection,
    publishBatches: [
      {
        id: 'batch-default-rp',
        name: 'default_resource_pack_v1',
        sourceDirectory: 'src/main/resources',
        outputPath: 'build/distributions/copperbench-assets-1.0.0.zip',
        sha256: '9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08',
        assetCount: 18,
        createdAt: '2026-08-19T08:00:00.000Z',
        assets: [
          'assets/mod/models/item/ruby.json',
          'assets/mod/textures/item/ruby.png'
        ]
      }
    ],
    recoveryState: null,
    schemaIncompatible: false
  };

  private initial(): BridgeState {
    return {
      currentScenarioId: 'ready',
      viewportState: 'ready',
      expectedUi: null,
      workbench: null,
      elements: [],
      elementEditors: {},
      tasks: {},
      taskLogs: {},
      taskDiagnostics: {},
      diagnostics: [],
      recoveryPoints: [],
      currentRecoveryPointId: null,
      historyComparison: null,
      operationApprovals: [],
      versionTracks: versionTracksData as unknown as VersionTracksProjection,
      publishBatches: [
        {
          id: 'batch-default-rp',
          name: 'default_resource_pack_v1',
          sourceDirectory: 'src/main/resources',
          outputPath: 'build/distributions/copperbench-assets-1.0.0.zip',
          sha256: '9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08',
          assetCount: 18,
          createdAt: '2026-08-19T08:00:00.000Z',
          assets: [
            'assets/mod/models/item/ruby.json',
            'assets/mod/textures/item/ruby.png'
          ]
        }
      ],
      recoveryState: null,
      schemaIncompatible: false
    };
  }

  private eventListeners = new Set<EventListener>();
  private stateListeners = new Set<StateListener>();
  private publishedDatagenTasks = new Set<UUID>();
  private timelineTimers: ReturnType<typeof setTimeout>[] = [];
  private sequenceCounter = 100;
  private procedureIrs = new Map<UUID, ProcedureIr>();
  private mockRegistries = initialMockRegistries();
  private sourceFiles = sourceFixtures();

  constructor() {
    this.loadScenario('ready');
  }

  public getState(): BridgeState {
    return this.state;
  }

  public onEvent(listener: EventListener): () => void {
    this.eventListeners.add(listener);
    return () => this.eventListeners.delete(listener);
  }

  public onStateChange(listener: StateListener): () => void {
    this.stateListeners.add(listener);
    listener(this.state);
    return () => this.stateListeners.delete(listener);
  }

  private notifyEvent(event: CoreEvent) {
    this.eventListeners.forEach((l) => l(event));
  }

  private notifyState() {
    this.stateListeners.forEach((l) => l(this.state));
  }

  public clearTimers() {
    this.timelineTimers.forEach((t) => clearTimeout(t));
    this.timelineTimers = [];
  }

  public loadScenario(scenarioId: string) {
    this.clearTimers();
    const scenario = SCENARIOS[scenarioId] || SCENARIOS['ready'];

    // Reset to a clean projection before replaying; scenario state must not
    // leak across switches (tasks, editors and diagnostics included).
    this.state = this.initial();
    this.sequenceCounter = 100;
    this.procedureIrs.clear();
    this.mockRegistries = initialMockRegistries();
    this.sourceFiles = sourceFixtures();

    // If extends, load base scenario first
    if (scenario.extendsScenarioId && SCENARIOS[scenario.extendsScenarioId]) {
      this.applyScenarioMessages(SCENARIOS[scenario.extendsScenarioId], false);
    }

    this.applyScenarioMessages(scenario, true);
    if (scenario.scenarioId === 'procedure-node-diagnostic') {
      this.procedureIrs.set('22222222-2222-4222-8222-222222222230', {
        schemaVersion: '1.0',
        trigger: 'no_ext_trigger',
        nodes: [
          {
            id: '44444444-4444-4444-8444-444444444441',
            type: 'event_trigger', kind: 'statement', x: 48, y: 48,
            fields: { trigger: 'no_ext_trigger' }, inputs: {},
            next: '44444444-4444-4444-8444-444444444442', unknown: false
          },
          {
            id: '44444444-4444-4444-8444-444444444442',
            type: 'call_procedure', kind: 'statement', x: 220, y: 48,
            fields: { procedureId: '', procedure: '' }, inputs: {}, next: null, unknown: false
          }
        ],
        dependencies: []
      });
    }
    this.state.expectedUi = scenario.expectedUi ?? null;
    this.notifyState();
  }

  private applyScenarioMessages(scenario: ScenarioDefinition, isTarget: boolean) {
    if (isTarget) {
      this.state.currentScenarioId = scenario.scenarioId;
      this.state.viewportState = scenario.viewportState;
      this.state.recoveryState = null;
    }

    for (const msg of scenario.initialMessages) {
      this.processMessage(msg);
    }

    if (isTarget && scenario.timeline) {
      for (const entry of scenario.timeline) {
        const timer = setTimeout(() => {
          this.processMessage(entry.message);
          this.notifyState();
        }, entry.afterMs);
        this.timelineTimers.push(timer);
      }
    }
  }

  private processMessage(msg: unknown) {
    if (!msg || typeof msg !== 'object') return;
    const envelope = msg as { messageType: string };

    if (envelope.messageType === 'query') {
      // An in-flight query is not a result; the projection must stay empty
      // until a query_result arrives (loading-workbench scenario).
      return;
    }

    if (envelope.messageType === 'query_result') {
      const qr = msg as QueryResult;
      if (qr.status !== 'succeeded' || !qr.data) return;
      if (qr.operation === 'get_workbench') {
        this.state.workbench = qr.data as WorkbenchProjection;
        if (this.state.workbench.recentElements) {
          // Merge recent elements if elements list is not yet populated
          if (this.state.elements.length === 0) {
            this.state.elements = [...this.state.workbench.recentElements];
          }
        }
      } else if (qr.operation === 'list_mod_elements') {
        const list = qr.data as ModElementListProjection;
        this.state.elements = list.items;
        if (list.availableTypes) this.state.availableElementTypes = [...list.availableTypes];
        this.updateWorkbenchCounts();
      } else if (qr.operation === 'get_mod_element_editor') {
        const editor = qr.data as ModElementEditorProjection;
        this.state.elementEditors[editor.element.id] = editor;
      } else if (qr.operation === 'get_history') {
        const history = qr.data as HistoryProjection;
        this.state.recoveryPoints = [...history.recoveryPoints];
        this.state.currentRecoveryPointId = history.currentRecoveryPointId;
      } else if (qr.operation === 'get_diff') {
        this.state.historyComparison = qr.data as HistoryComparison;
      } else if (qr.operation === 'list_operation_approvals') {
        const approvals = qr.data as OperationApprovalListProjection;
        this.state.operationApprovals = [...approvals.items];
      }
    } else if (envelope.messageType === 'command_result') {
      const cr = msg as CommandResult;
      if (cr.status === 'rejected') {
        if (cr.conflict) {
          this.state.viewportState = 'conflict';
        } else if (cr.denial) {
          this.state.viewportState = 'permission_denied';
          // The denial fact states the session's current profile; keep the
          // projection consistent instead of letting the UI re-derive it.
          if (this.state.workbench) {
            this.state.workbench.permission.profile = cr.denial.currentProfile;
          }
        } else {
          this.state.viewportState = 'error';
        }
      }
      if (cr.diagnostics && cr.diagnostics.length > 0) {
        this.state.diagnostics = [...cr.diagnostics];
      }
    } else if (envelope.messageType === 'handshake_result') {
      const hr = msg as HandshakeResult;
      if (hr.status === 'incompatible') {
        this.state.schemaIncompatible = true;
        if (hr.diagnostics.length > 0) {
          this.state.diagnostics = [...hr.diagnostics];
        }
      } else {
        this.state.schemaIncompatible = false;
      }
    } else if (envelope.messageType === 'event') {
      const ev = msg as CoreEvent;
      this.applyEvent(ev);
      this.notifyEvent(ev);
    }
  }

  /**
   * Startup schema negotiation. The mock core speaks 1.0; the
   * schema-incompatible fixture models a core whose versions cannot match
   * the UI's, which keeps the flag and diagnostic set by the fixture.
   */
  public async negotiateHandshake(request: HandshakeRequest): Promise<HandshakeResult> {
    if (this.state.schemaIncompatible || !request.supportedSchemaVersions.includes('1.0')) {
      return {
        messageType: 'handshake_result',
        requestId: request.requestId,
        status: 'incompatible',
        selectedSchemaVersion: null,
        coreSchemaVersions: ['1.0'],
        diagnostics:
          this.state.diagnostics.length > 0
            ? this.state.diagnostics
            : [
                {
                  code: 'UI_CORE_SCHEMA_INCOMPATIBLE',
                  severity: 'error',
                  message: {
                    key: 'diagnostic.ui_core_schema_incompatible',
                    fallback: 'The UI and Java Core do not support a common schema version.',
                    args: {
                      ui: request.supportedSchemaVersions.join(', '),
                      core: '1.0'
                    }
                  },
                  path: null,
                  elementId: null,
                  recoverable: false,
                  actions: []
                }
              ]
      };
    }
    return {
      messageType: 'handshake_result',
      requestId: request.requestId,
      status: 'compatible',
      selectedSchemaVersion: '1.0',
      coreSchemaVersions: ['1.0'],
      diagnostics: []
    };
  }

  private applyEvent(ev: CoreEvent) {
    if (this.state.workbench && ev.revision) {
      this.state.workbench.workspace.revision = ev.revision;
    }

    switch (ev.event) {
      case 'workspace_revision_advanced': {
        if (this.state.workbench) {
          this.state.workbench.workspace.revision = ev.revision;
        }
        break;
      }
      case 'mod_element_created': {
        const elem = ev.payload.element;
        const exists = this.state.elements.some((e) => e.id === elem.id);
        if (!exists) {
          this.state.elements.unshift(elem);
          this.updateWorkbenchCounts();
        }
        break;
      }
      case 'mod_element_updated': {
        const elem = ev.payload.element;
        this.state.elements = this.state.elements.map((e) =>
          e.id === elem.id ? elem : e
        );
        this.updateWorkbenchCounts();
        break;
      }
      case 'procedure_updated': {
        const elem = ev.payload.element;
        this.state.elements = this.state.elements.map((e) =>
          e.id === elem.id ? elem : e
        );
        this.updateWorkbenchCounts();
        break;
      }
      case 'registry_updated':
        break;
      case 'mod_element_deleted': {
        this.state.elements = this.state.elements.filter(
          (e) => e.id !== ev.payload.elementId
        );
        delete this.state.elementEditors[ev.payload.elementId];
        this.updateWorkbenchCounts();
        break;
      }
      case 'diagnostics_changed': {
        this.state.diagnostics = ev.payload.diagnostics;
        const grouped: BridgeState['taskDiagnostics'] = {};
        for (const diagnostic of ev.payload.diagnostics) {
          for (const action of diagnostic.actions) {
            if (action.kind !== 'open_logs') continue;
            const payloadTaskId = typeof action.payload?.taskId === 'string' ? action.payload.taskId : null;
            const taskId = payloadTaskId && this.state.tasks[payloadTaskId]
              ? payloadTaskId
              : action.target && this.state.tasks[action.target] ? action.target : null;
            if (!taskId) continue;
            grouped[taskId] = [...(grouped[taskId] ?? []), diagnostic];
          }
        }
        this.state.taskDiagnostics = { ...this.state.taskDiagnostics, ...grouped };
        break;
      }
      case 'task_started':
      case 'task_progressed':
      case 'task_completed': {
        const task = ev.payload.task;
        this.state.tasks[task.id] = task;
        if (this.state.workbench) {
          this.state.workbench.activeTasks = Object.values(this.state.tasks).filter(
            (t) => t.state === 'running' || t.state === 'queued'
          );
        }
        break;
      }
      case 'task_log_appended': {
        const { taskId, entries } = ev.payload;
        if (!this.state.taskLogs[taskId]) {
          this.state.taskLogs[taskId] = [];
        }
        this.state.taskLogs[taskId].push(...entries);
        break;
      }
      case 'connectivity_changed': {
        if (this.state.workbench) {
          this.state.workbench.connection = ev.payload;
        }
        if (ev.payload.network === 'offline') {
          this.state.viewportState = 'offline';
        }
        break;
      }
      case 'capabilities_changed': {
        if (this.state.workbench) {
          this.state.workbench.capabilities = ev.payload.capabilities;
        }
        break;
      }
      case 'bridge_recovery_required': {
        this.state.viewportState = 'recovery';
        this.state.recoveryState = ev.payload;
        break;
      }
    }
  }

  private updateWorkbenchCounts() {
    if (!this.state.workbench) return;
    const total = this.state.elements.length;
    const valid = this.state.elements.filter((e) => e.state === 'valid').length;
    const draft = this.state.elements.filter((e) => e.state === 'draft').length;
    const invalid = this.state.elements.filter((e) => e.state === 'invalid').length;
    const unsupported = this.state.elements.filter((e) => e.state === 'unsupported').length;

    this.state.workbench.elementCounts = { total, valid, draft, invalid, unsupported };
    this.state.workbench.recentElements = this.state.elements.slice(0, 5);
  }

  private getMockProcedure(elementId: UUID): ProcedureIr {
    const existing = this.procedureIrs.get(elementId);
    if (existing) return existing;
    const created: ProcedureIr = {
      schemaVersion: '1.0',
      trigger: 'no_ext_trigger',
      nodes: [
        {
          id: generateUUID(),
          type: 'event_trigger',
          kind: 'statement',
          x: 48,
          y: 48,
          fields: { trigger: 'no_ext_trigger' },
          inputs: {},
          next: null,
          unknown: false
        }
      ],
      dependencies: []
    };
    this.procedureIrs.set(elementId, created);
    return created;
  }

  private applyMockProcedureEdits(elementId: UUID, edits: Array<Record<string, unknown>>): ProcedureIr {
    const current = this.getMockProcedure(elementId);
    let trigger = current.trigger;
    let nodes = current.nodes.map((node) => ({
      ...node,
      fields: { ...node.fields },
      inputs: { ...node.inputs }
    }));
    for (const edit of edits) {
      const operation = String(edit.operation ?? '');
      if (operation === 'add_node' && edit.node) {
        nodes.push(edit.node as ProcedureNode);
      } else if (operation === 'update_node') {
        nodes = nodes.map((node) => node.id === edit.nodeId ? {
          ...node,
          fields: edit.fields ? { ...node.fields, ...(edit.fields as ProcedureNode['fields']) } : node.fields,
          x: typeof edit.x === 'number' ? edit.x : node.x,
          y: typeof edit.y === 'number' ? edit.y : node.y
        } : node);
      } else if (operation === 'replace_node' && edit.node) {
        const replacement = edit.node as ProcedureNode;
        nodes = nodes.map((node) => node.id === edit.nodeId ? {
          ...replacement,
          id: node.id,
          fields: { ...(replacement.fields ?? {}) },
          inputs: { ...(replacement.inputs ?? {}) },
          unknown: false
        } : node);
      } else if (operation === 'move_node') {
        nodes = nodes.map((node) => node.id === edit.nodeId ? {
          ...node,
          x: Number(edit.x),
          y: Number(edit.y)
        } : node);
      } else if (operation === 'delete_node') {
        nodes = nodes
          .filter((node) => node.id !== edit.nodeId)
          .map((node) => ({
            ...node,
            inputs: Object.fromEntries(Object.entries(node.inputs).filter(([, id]) => id !== edit.nodeId)),
            next: node.next === edit.nodeId ? null : node.next
          }));
      } else if (operation === 'connect') {
        nodes = nodes.map((node) => {
          if (node.id !== edit.sourceNodeId) return node;
          const port = String(edit.port);
          if (port === 'next') return { ...node, next: String(edit.targetNodeId) };
          return { ...node, inputs: { ...node.inputs, [port]: String(edit.targetNodeId) } };
        });
      } else if (operation === 'disconnect') {
        nodes = nodes.map((node) => {
          if (node.id !== edit.sourceNodeId) return node;
          const port = String(edit.port);
          if (port === 'next') return { ...node, next: null };
          const inputs = { ...node.inputs };
          delete inputs[port];
          return { ...node, inputs };
        });
      } else if (operation === 'set_trigger') {
        trigger = String(edit.trigger);
      }
    }
    const result: ProcedureIr = { ...current, trigger, nodes };
    this.procedureIrs.set(elementId, result);
    return result;
  }

  private mockReferences(target = ''): WorkspaceReferenceProjection {
    const nodes: WorkspaceReferenceProjection['nodes'] = [
      ...this.state.elements.map((element) => ({
        id: element.id,
        kind: 'element' as const,
        type: element.type,
        name: element.name,
        displayName: element.displayName
      })),
      ...Object.entries(this.mockRegistries ?? {}).flatMap(([type, entries]) =>
        entries.map((entry) => ({
          id: entry.id,
          kind: 'registry' as const,
          type,
          name: entry.key ?? entry.name ?? '',
          displayName: entry.key ?? entry.name ?? ''
        })))
    ];
    const edges: WorkspaceReferenceProjection['edges'] = [];
    for (const [elementId, ir] of this.procedureIrs.entries()) {
      const source = this.state.elements.find((candidate) => candidate.id === elementId);
      if (!source) continue;
      for (const node of ir.nodes) {
        let kind = '';
        let rawTarget = '';
        let resolved: ModElementSummary | RegistryEntry | undefined;
        if (node.type === 'call_procedure') {
          kind = 'procedure';
          rawTarget = String(node.fields.procedureId ?? node.fields.procedure ?? '');
          resolved = this.state.elements.find((candidate) => candidate.type === 'procedure'
            && (candidate.id === rawTarget || candidate.name === rawTarget || candidate.displayName === rawTarget));
        } else if (node.type.startsWith('variables_get_') || node.type.startsWith('variables_set_')) {
          kind = 'variable';
          rawTarget = String(node.fields.variableId ?? node.fields.VAR ?? node.fields.name ?? '');
          resolved = this.mockRegistries.variables.find((candidate) => candidate.id === rawTarget || candidate.name === rawTarget);
        } else if (node.type === 'mcitem_all' || node.type === 'mcitem_allblocks') {
          kind = 'resource';
          rawTarget = String(node.fields.value ?? '');
        }
        if (!kind || !rawTarget) continue;
        const targetId = resolved?.id ?? null;
        const resolvedName = 'displayName' in (resolved ?? {})
          ? (resolved as ModElementSummary).displayName
          : (resolved as RegistryEntry | undefined)?.name;
        edges.push({
          id: generateUUID(),
          sourceId: elementId,
          sourcePath: `/procedureIr/nodes/${node.id}`,
          target: rawTarget,
          targetId,
          kind,
          sourceKind: 'element',
          sourceType: source.type,
          sourceName: source.name,
          sourceDisplayName: source.displayName,
          targetKind: resolved ? ('type' in resolved ? 'element' : 'registry') : null,
          targetType: resolved ? ('type' in resolved ? String((resolved as ModElementSummary).type) : 'variables') : null,
          targetName: resolvedName ?? rawTarget,
          targetDisplayName: resolvedName ?? null
        });
      }
    }
    return {
      revision: this.state.workbench?.workspace.revision ?? 42,
      nodes,
      edges: target ? edges.filter((edge) => edge.target === target || edge.targetId === target) : edges,
      diagnostics: [],
      stats: { indexedElements: this.state.elements.length, edgeCount: edges.length, incremental: true }
    };
  }

  private mockProcedureProjection(elementId: UUID): ProcedureEditorProjection | null {
    const element = this.state.elements.find((candidate) => candidate.id === elementId);
    if (!element) return null;
    const ir = this.getMockProcedure(elementId);
    const referenceGraph = this.mockReferences();
    const inbound = referenceGraph.edges.filter((edge) => edge.targetId === elementId)
      .map((edge) => ({ ...edge, direction: 'inbound' as const }));
    const outbound = referenceGraph.edges.filter((edge) => edge.sourceId === elementId)
      .map((edge) => ({ ...edge, direction: 'outbound' as const }));
    const byKind = [...inbound, ...outbound].reduce<Record<string, number>>((accumulator, edge) => {
      accumulator[edge.kind] = (accumulator[edge.kind] ?? 0) + 1;
      return accumulator;
    }, {});
    return {
      element,
      baseRevision: this.state.workbench?.workspace.revision ?? 42,
      readOnly: this.state.workbench?.permission.profile === 'read_only',
      ir,
      triggerCatalog: [
        { id: 'mod_serverload', label: { key: 'trigger.mod_serverload', fallback: '服务器启动' }, dependencies: [] },
        { id: 'player_ticks', label: { key: 'trigger.player_ticks', fallback: '玩家更新' },
          dependencies: [{ name: 'entity', type: 'entity' }, { name: 'x', type: 'number' }, { name: 'y', type: 'number' }, { name: 'z', type: 'number' }] }
      ],
      nodeCatalog: [
        ['controls_if', 'control', '条件', 'statement'],
        ['controls_repeat_ext', 'control', '重复循环', 'statement'],
        ['controls_while', 'control', '条件循环', 'statement'],
        ['math_number', 'value', '数值', 'number'],
        ['math_binary_ops', 'value', '数值运算', 'number'],
        ['text', 'value', '文本', 'string'],
        ['logic_boolean', 'value', '布尔值', 'logic'],
        ['logic_binary_ops', 'value', '布尔运算', 'logic'],
        ['variables_get_number', 'variable', '读取变量', 'number'],
        ['variables_set_number', 'variable', '设置变量', 'statement'],
        ['entity_from_deps', 'context', '上下文实体', 'entity'],
        ['coord_x', 'context', '上下文 X', 'number'],
        ['coord_y', 'context', '上下文 Y', 'number'],
        ['coord_z', 'context', '上下文 Z', 'number'],
        ['mcitem_all', 'context', '物品引用', 'itemstack'],
        ['call_procedure', 'procedure', '调用 Procedure', 'statement'],
        ['return_number', 'procedure', '返回数值', 'statement']
      ].map(([type, category, label, output]) => ({
        type,
        category,
        label: { key: `procedure.node.${type}`, fallback: label },
        output,
        availability: 'available' as const,
        reasonCode: null
      })),
      symbols: {
        variables: ir.nodes.flatMap((node) => {
          if (node.type !== 'variables_get_number' && node.type !== 'variables_set_number') return [];
          const name = String(node.fields.VAR ?? '');
          const registry = this.mockRegistries.variables.find((entry) => entry.name === name);
          return [{
            nodeId: node.id,
            name,
            access: node.type === 'variables_get_number' ? 'read' as const : 'write' as const,
            registryEntryId: registry?.id ?? null,
            dataType: registry?.dataType ?? null,
            scope: registry?.scope ?? null
          }];
        }),
        availableVariables: this.mockRegistries.variables.map((entry) => ({
          id: entry.id,
          name: entry.name ?? '',
          dataType: entry.dataType ?? 'unknown',
          scope: entry.scope ?? 'global'
        })),
        availableProcedures: this.state.elements.filter((candidate) => candidate.type === 'procedure').map((candidate) => ({
          id: candidate.id,
          name: candidate.name,
          displayName: candidate.displayName
        })),
        resources: ir.nodes.flatMap((node) => node.type === 'mcitem_all'
          ? [{ nodeId: node.id, kind: 'item', target: String(node.fields.value ?? '') }]
          : []),
        calls: ir.nodes.flatMap((node) => {
          if (node.type !== 'call_procedure') return [];
          const target = String(node.fields.procedureId ?? node.fields.procedure ?? '');
          const resolved = this.state.elements.find((candidate) => candidate.type === 'procedure'
            && (candidate.id === target || candidate.name === target || candidate.displayName === target));
          return [{
            nodeId: node.id,
            target,
            targetId: resolved?.id ?? null,
            targetName: resolved?.name ?? target
          }];
        }),
        stats: {
          variableCount: ir.nodes.filter((node) => node.type === 'variables_get_number' || node.type === 'variables_set_number').length,
          resourceCount: ir.nodes.filter((node) => node.type === 'mcitem_all').length,
          callCount: ir.nodes.filter((node) => node.type === 'call_procedure').length
        }
      },
      sourcePreview: `// Read-only Procedure IR preview\ntrigger ${ir.trigger}\n${ir.nodes.map((node) => `${node.type} ${node.id}`).join('\n')}`,
      sourceOwnership: 'generated',
      references: this.mockReferences(elementId),
      relationships: {
        inbound,
        outbound,
        stats: { inboundCount: inbound.length, outboundCount: outbound.length, totalCount: inbound.length + outbound.length, byKind }
      }
    };
  }

  private mockPlanReview(operations: WorkspacePlan['operations'], semanticDiff: Record<string, unknown>[], changedPaths: string[]): WorkspacePlan['review'] {
    const operationCounts = new Map<string, number>();
    operations.forEach((step) => operationCounts.set(step.operation, (operationCounts.get(step.operation) ?? 0) + 1));
    const affectedElements = semanticDiff.filter((item) => String(item.kind ?? '').startsWith('element_')).length;
    const affectedRegistries = semanticDiff.filter((item) => item.kind === 'registry_updated').length;
    const creates = semanticDiff.filter((item) => item.kind === 'element_created').length;
    const deletes = semanticDiff.filter((item) => item.kind === 'element_deleted').length;
    return {
      summary: {
        operationCount: operations.length,
        affectedObjectCount: semanticDiff.length,
        affectedElementCount: affectedElements,
        affectedRegistryCount: affectedRegistries,
        createCount: creates,
        updateCount: Math.max(0, semanticDiff.length - creates - deletes),
        deleteCount: deletes,
        changedPathCount: changedPaths.length,
        scope: semanticDiff.length > 1 ? 'multi_object' : 'single_object',
        highImpact: semanticDiff.length >= 5 || operations.length >= 5
      },
      operationGroups: Array.from(operationCounts.entries()).map(([operation, count]) => ({
        operation: operation as WorkspacePlan['operations'][number]['operation'], count
      })),
      affectedObjects: semanticDiff as unknown as WorkspacePlan['review']['affectedObjects'],
      changedPaths
    };
  }

  /* =========================================================================
   * Interactive Dispatchers (Command / Query)
   * ========================================================================= */

  public async sendCommand<T>(command: Command<T>): Promise<CommandResult> {
    const currentRevision = this.state.workbench?.workspace.revision ?? 42;
    const workspaceId = this.state.workbench?.workspace.id ?? '11111111-1111-4111-8111-111111111111';

    // 1. Permission Check
    if (this.state.workbench?.permission.profile === 'read_only') {
      const result: CommandResult = {
        messageType: 'command_result',
        schemaVersion: '1.0',
        requestId: command.requestId,
        workspaceId,
        operation: command.operation,
        status: 'rejected',
        newRevision: currentRevision,
        recoveryPointId: null,
        task: null,
        data: null,
        conflict: null,
        denial: {
          currentProfile: 'read_only',
          requiredProfile: 'workspace',
          approvalRequired: false,
          protectedOperation: false
        },
        diagnostics: [
          {
            code: 'PERMISSION_PROFILE_DENIED',
            severity: 'error',
            message: {
              key: 'diagnostic.permission_profile_denied',
              fallback: 'Workspace permission is required to perform this action.'
            },
            path: null,
            recoverable: true,
            actions: [
              {
                id: 'request_workspace_permission',
                label: { key: 'action.request_permission', fallback: 'Request Elevation' },
                kind: 'request_permission',
                target: 'workspace'
              }
            ]
          }
        ]
      };
      this.state.viewportState = 'permission_denied';
      this.notifyState();
      return result;
    }

    // 2. Revision Check
    if (command.expectedRevision !== currentRevision) {
      const result: CommandResult = {
        messageType: 'command_result',
        schemaVersion: '1.0',
        requestId: command.requestId,
        workspaceId,
        operation: command.operation,
        status: 'rejected',
        newRevision: currentRevision,
        recoveryPointId: null,
        task: null,
        data: null,
        conflict: {
          expectedRevision: command.expectedRevision,
          actualRevision: currentRevision,
          changedPaths: []
        },
        denial: null,
        diagnostics: [
          {
            code: 'WORKSPACE_REVISION_CONFLICT',
            severity: 'error',
            message: {
              key: 'diagnostic.workspace_revision_conflict',
              fallback: `Workspace changed by another writer (Expected: ${command.expectedRevision}, Current: ${currentRevision}).`
            },
            path: null,
            recoverable: true,
            actions: [
              {
                id: 'refresh_element',
                label: { key: 'action.refresh', fallback: 'Review Latest Changes' },
                kind: 'refresh'
              }
            ]
          }
        ]
      };
      this.state.viewportState = 'conflict';
      this.notifyState();
      return result;
    }

    // 3. Operation Execution
    const newRevision = currentRevision + 1;

    switch (command.operation) {
      case 'update_workspace_file': {
        const payload = command.payload as { relativePath: string; content: string; expectedSha256: string };
        const file = this.sourceFiles.get(payload.relativePath);
        const currentHash = file ? await sourceHash(file.content) : '';
        const code = !file ? 'WORKSPACE_SOURCE_NOT_FOUND' : !file.editable ? 'WORKSPACE_SOURCE_READ_ONLY'
          : currentHash !== payload.expectedSha256 ? 'WORKSPACE_SOURCE_CONFLICT'
            : new TextEncoder().encode(payload.content).length > 1048576 ? 'WORKSPACE_SOURCE_TOO_LARGE' : null;
        if (code) return { messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId,
          workspaceId, operation: command.operation, status: 'rejected', newRevision: currentRevision,
          diagnostics: [{ code, severity: 'error', message: { key: `diagnostic.${code.toLowerCase()}`, fallback: code },
            path: payload.relativePath, recoverable: true, actions: [] }] };
        const changed = file!.content !== payload.content;
        const saved = { ...file!, content: payload.content, sha256: await sourceHash(payload.content), size: new TextEncoder().encode(payload.content).length };
        this.sourceFiles.set(payload.relativePath, saved);
        const revision = changed ? newRevision : currentRevision;
        if (this.state.workbench) this.state.workbench.workspace.revision = revision;
        this.state.viewportState = 'ready';
        this.notifyEvent({ messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId,
          revision, sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(), causedByRequestId: command.requestId,
          event: 'workspace_revision_advanced', payload: { changedPaths: [payload.relativePath], actor: 'ui' } });
        this.notifyState();
        return { messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId,
          workspaceId, operation: command.operation, status: 'committed', newRevision: revision,
          data: { relativePath: payload.relativePath, sha256: saved.sha256, size: saved.size, changed }, diagnostics: [] };
      }
      case 'create_task_authorization':
      case 'revoke_task_authorization': {
        const payload = command.payload as unknown as import('../types/contract').TaskAuthorizationRequest & { authorizationId?: string };
        const now = new Date();
        const grant: import('../types/contract').TaskAuthorization | undefined = command.operation === 'create_task_authorization'
          ? { label: payload.label, root: payload.root, capabilities: payload.capabilities, serverEulaAccepted: payload.serverEulaAccepted,
              schemaVersion: '1.0', id: generateUUID(), issuedAt: now.toISOString(),
              expiresAt: new Date(now.getTime() + payload.ttlSeconds * 1000).toISOString(), revoked: false, active: true }
          : this.taskAuthorizations.find(item => item.id === payload.authorizationId);
        if (grant && command.operation === 'create_task_authorization') this.taskAuthorizations.push(grant);
        if (grant && command.operation === 'revoke_task_authorization') { grant.revoked = true; grant.active = false; }
        return { messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId,
          workspaceId, operation: command.operation, status: grant ? 'completed' : 'failed', newRevision: currentRevision,
          data: grant as unknown as CommandResultData, diagnostics: [] };
      }
      case 'create_mod_element': {
        const payload = command.payload as unknown as CreateModElementPayload;
        const newId = generateUUID();
        const newElement: ModElementSummary = {
          id: newId,
          type: payload.elementType,
          name: payload.name,
          displayName: payload.name
            .split('_')
            .map((s) => s.charAt(0).toUpperCase() + s.slice(1))
            .join(' '),
          state: 'draft',
          ownership: 'generated',
          updatedAt: new Date().toISOString(),
          diagnostics: { error: 0, warning: 0, info: 0 }
        };

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'create_mod_element',
          status: 'committed',
          newRevision,
          recoveryPointId: `rec-${generateUUID().slice(0, 8)}`,
          task: null,
          data: { element: newElement },
          conflict: null,
          denial: null,
          diagnostics: []
        };

        // Advance Revision and add element
        if (this.state.workbench) {
          this.state.workbench.workspace.revision = newRevision;
        }
        this.state.elements.unshift(newElement);
        this.updateWorkbenchCounts();

        const createdEvent: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: newRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'mod_element_created',
          causedByRequestId: command.requestId,
          payload: { element: newElement }
        };
        this.notifyEvent(createdEvent);
        this.notifyState();
        return result;
      }

      case 'import_asset_batch': {
        const payload = command.payload as unknown as { planToken: string; confirmReplace?: boolean };
        const replacing = payload.planToken.includes('replace-1');
        if (replacing && !payload.confirmReplace) {
          return {
            messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
            operation: 'import_asset_batch', status: 'rejected', newRevision: currentRevision, recoveryPointId: null,
            task: null, data: null, conflict: null, denial: null,
            diagnostics: [{
              code: 'ASSET_IMPORT_REPLACE_CONFIRMATION_REQUIRED', severity: 'error',
              message: { key: 'diagnostic.asset_import_replace_confirmation_required', fallback: 'Replacement confirmation required.' },
              path: '/confirmReplace', recoverable: true, actions: []
            }]
          };
        }
        const newRevision = currentRevision + 1;
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        const result: CommandResult = {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
          operation: 'import_asset_batch', status: 'committed', newRevision, recoveryPointId: generateUUID(),
          task: null,
          data: { complete: true, importedCount: 2, skippedIdenticalCount: 0, createCount: replacing ? 1 : 2, replaceCount: replacing ? 1 : 0 },
          conflict: null, denial: null, diagnostics: []
        };
        this.notifyEvent({
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId, revision: newRevision,
          sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(), event: 'assets_imported',
          causedByRequestId: command.requestId, payload: result.data ?? {}
        });
        this.notifyState();
        return result;
      }

      case 'move_asset': {
        const payload = command.payload as unknown as { planToken: string };
        const newRevision = currentRevision + 1;
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        const target = decodeURIComponent(payload.planToken.split('::')[1] ?? 'assets/coppertrails/textures/block/moved.png');
        const result: CommandResult = {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
          operation: 'move_asset', status: 'committed', newRevision, recoveryPointId: generateUUID(),
          task: null,
          data: { complete: true, targetRelativePath: target, rewrittenReferences: 1 },
          conflict: null, denial: null, diagnostics: []
        };
        this.notifyEvent({
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId, revision: newRevision,
          sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(), event: 'asset_moved',
          causedByRequestId: command.requestId, payload: { complete: true, targetRelativePath: target }
        });
        this.notifyState();
        return result;
      }

      case 'delete_asset': {
        const payload = command.payload as unknown as { planToken: string; confirmAffectedReferences?: boolean };
        const [, mode, ids = ''] = payload.planToken.split('::');
        if (mode === 'confirm' && !payload.confirmAffectedReferences) {
          return {
            messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
            operation: 'delete_asset', status: 'rejected', newRevision: currentRevision, recoveryPointId: null,
            task: null, data: null, conflict: null, denial: null,
            diagnostics: [{ code: 'ASSET_DELETE_CONFIRMATION_REQUIRED', severity: 'error', path: '/confirmAffectedReferences',
              recoverable: true, actions: [], message: { key: 'diagnostic.asset_delete_failed',
                fallback: 'Confirm the listed usage before deleting assets that are not cleanup candidates.' } }]
          };
        }
        const deletedIds = ids.split(',').filter(Boolean);
        deletedIds.forEach((id) => mockDeletedAssetIds.add(id));
        const deletedPaths = deletedIds.map((id) => mockAssetProjection().assets.find((asset) => asset.id === id)?.relativePath ?? id);
        const newRevision = currentRevision + 1;
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        const deleted = { complete: true, deletedPaths, deletedAssetIds: deletedIds };
        this.notifyEvent({
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId, revision: newRevision,
          sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(), event: 'asset_deleted',
          causedByRequestId: command.requestId, payload: deleted
        });
        this.notifyState();
        return {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
          operation: 'delete_asset', status: 'committed', newRevision, recoveryPointId: generateUUID(),
          task: null, data: deleted, conflict: null, denial: null, diagnostics: []
        };
      }

      case 'import_asset': {
        const payload = command.payload as unknown as { planToken: string; confirmReplace?: boolean };
        const replacing = payload.planToken.includes('REPLACE');
        if (replacing && !payload.confirmReplace) {
          return {
            messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
            operation: 'import_asset', status: 'rejected', newRevision: currentRevision, recoveryPointId: null,
            task: null, data: null, conflict: null, denial: null,
            diagnostics: [{
              code: 'ASSET_IMPORT_REPLACE_CONFIRMATION_REQUIRED', severity: 'error',
              message: { key: 'diagnostic.asset_import_replace_confirmation_required', fallback: 'Replacement confirmation required.' },
              path: '/confirmReplace', recoverable: true, actions: []
            }]
          };
        }
        const newRevision = currentRevision + 1;
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        const result: CommandResult = {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
          operation: 'import_asset', status: 'committed', newRevision, recoveryPointId: generateUUID(),
          task: null,
          data: { complete: true, conflict: replacing ? 'REPLACE' : 'CREATE' },
          conflict: null, denial: null, diagnostics: []
        };
        this.notifyEvent({
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId, revision: newRevision,
          sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(), event: 'asset_imported',
          causedByRequestId: command.requestId, payload: { complete: true }
        });
        this.notifyState();
        return result;
      }

      case 'apply_workspace_plan': {
        const payload = command.payload as unknown as { plan?: WorkspacePlan };
        const plan = payload.plan;
        if (!plan) throw new Error('Workspace plan is required.');
        for (const step of plan.operations) {
          if (step.operation === 'rename_registry_entry') {
            const entryId = String(step.payload.entryId ?? '');
            const newName = String(step.payload.newName ?? '');
            const registry = this.mockRegistries.variables.find((entry) => entry.id === entryId);
            if (!registry || !newName) continue;
            const oldName = registry.name ?? '';
            registry.name = newName;
            for (const [elementId, ir] of this.procedureIrs.entries()) {
              const nextNodes = ir.nodes.map((node) => {
                if ((node.type === 'variables_get_number' || node.type === 'variables_set_number')
                    && String(node.fields.VAR ?? '') === oldName) {
                  return { ...node, fields: { ...node.fields, VAR: newName } };
                }
                return node;
              });
              this.procedureIrs.set(elementId, { ...ir, nodes: nextNodes });
            }
          } else if (step.operation === 'create_mod_element') {
            const plannedId = step.plannedId ?? generateUUID();
            const elementType = String(step.payload.elementType ?? 'procedure');
            const name = String(step.payload.name ?? 'planned_element');
            const newElement: ModElementSummary = {
              id: plannedId,
              type: elementType as ModElementSummary['type'],
              name,
              displayName: name.split('_').map((part) => part ? part[0].toUpperCase() + part.slice(1) : part).join(' '),
              state: 'valid', ownership: 'generated', updatedAt: new Date().toISOString(),
              diagnostics: { error: 0, warning: 0, info: 0 }
            };
            this.state.elements.unshift(newElement);
            if (elementType === 'procedure') {
              const initialValues = (step.payload.initialValues ?? {}) as Record<string, unknown>;
              const supplied = initialValues.procedureIr as ProcedureIr | undefined;
              if (supplied) this.procedureIrs.set(plannedId, supplied);
              else this.getMockProcedure(plannedId);
            }
          } else if (step.operation === 'update_procedure') {
            const elementId = String(step.payload.elementId ?? '') as UUID;
            const edits = (step.payload.edits ?? []) as Array<Record<string, unknown>>;
            if (elementId) this.applyMockProcedureEdits(elementId, edits);
          } else if (step.operation === 'update_mod_element') {
            const elementId = String(step.payload.elementId ?? '') as UUID;
            const element = this.state.elements.find((candidate) => candidate.id === elementId);
            if (element) {
              element.state = 'valid';
              element.updatedAt = new Date().toISOString();
              element.diagnostics = { error: 0, warning: 0, info: 0 };
            }
          }
        }
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        this.updateWorkbenchCounts();
        const recoveryPointId = `rec-${generateUUID().slice(0, 8)}`;
        const result: CommandResult = {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId,
          workspaceId, operation: 'apply_workspace_plan', status: 'committed', newRevision,
          recoveryPointId, task: null,
          data: { planId: plan.planId, semanticDiff: plan.semanticDiff, changedPaths: plan.changedPaths, idempotentReplay: false },
          conflict: null, denial: null, diagnostics: []
        };
        const event: CoreEvent = {
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId,
          revision: newRevision, sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(),
          event: 'workspace_plan_applied', causedByRequestId: command.requestId,
          payload: {
            planId: plan.planId,
            idempotencyKey: plan.idempotencyKey,
            operationCount: plan.operationCount,
            targetDigest: plan.targetDigest,
            idempotentReplay: false,
            semanticDiff: plan.semanticDiff,
            changedPaths: plan.changedPaths
          }
        };
        this.notifyEvent(event);
        this.notifyState();
        return result;
      }

      case 'update_mod_element': {
        const payload = command.payload as unknown as UpdateModElementPayload;
        // Check for simulated validation error
        const hardnessChange = payload.changes.find((c) => c.path === '/hardness' || c.path === '/fields/hardness');
        if (
          hardnessChange &&
          typeof hardnessChange.value === 'number' &&
          (hardnessChange.value < 0 || hardnessChange.value > 100)
        ) {
          const result: CommandResult = {
            messageType: 'command_result',
            schemaVersion: '1.0',
            requestId: command.requestId,
            workspaceId,
            operation: 'update_mod_element',
            status: 'rejected',
            newRevision: currentRevision,
            recoveryPointId: null,
            task: null,
            data: null,
            conflict: null,
            denial: null,
            diagnostics: [
              {
                code: 'FIELD_VALUE_OUT_OF_RANGE',
                severity: 'error',
                message: {
                  key: 'diagnostic.field_value_out_of_range',
                  fallback: 'Hardness must be between 0 and 100.',
                  args: { min: 0, max: 100 }
                },
                path: hardnessChange.path,
                elementId: payload.elementId,
                recoverable: true,
                actions: [
                  {
                    id: 'open_invalid_field',
                    label: { key: 'action.open_field', fallback: 'Locate Invalid Field' },
                    kind: 'open_field',
                    target: hardnessChange.path
                  }
                ]
              }
            ]
          };
          this.state.diagnostics = [...result.diagnostics];
          this.notifyState();
          return result;
        }

        // Apply update
        let updatedElem: ModElementSummary | null = null;
        this.state.elements = this.state.elements.map((e) => {
          if (e.id === payload.elementId) {
            updatedElem = {
              ...e,
              state: 'valid',
              updatedAt: new Date().toISOString()
            };
            return updatedElem;
          }
          return e;
        });

        if (this.state.elementEditors[payload.elementId]) {
          const editor = this.state.elementEditors[payload.elementId];
          const allFields = editor.sections.flatMap((s) => s.fields);
          for (const change of payload.changes || []) {
            const field = allFields.find(
              (f) =>
                f.path === change.path ||
                f.path === `/fields${change.path}` ||
                change.path === `/fields${f.path}` ||
                f.path.replace('/fields', '') === change.path ||
                (f.path === '/title' && (change.path === '/fields/achievementName' || change.path === '/fields/title')) ||
                (f.path === '/description' && (change.path === '/fields/achievementDescription' || change.path === '/fields/description')) ||
                (f.path === '/icon' && (change.path === '/fields/achievementIcon' || change.path === '/fields/icon')) ||
                (f.path === '/frame' && (change.path === '/fields/achievementType' || change.path === '/fields/frame'))
            );
            if (field) {
              field.value = change.value;
            }
          }
        }

        if (this.state.workbench) {
          this.state.workbench.workspace.revision = newRevision;
        }

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'update_mod_element',
          status: 'committed',
          newRevision,
          recoveryPointId: `rec-${generateUUID().slice(0, 8)}`,
          task: null,
          data: updatedElem ? { element: updatedElem } : null,
          conflict: null,
          denial: null,
          diagnostics: []
        };

        if (updatedElem) {
          const updatedEvent: CoreEvent = {
            messageType: 'event',
            schemaVersion: '1.0',
            eventId: generateUUID(),
            workspaceId,
            revision: newRevision,
            sequence: ++this.sequenceCounter,
            occurredAt: new Date().toISOString(),
            event: 'mod_element_updated',
            causedByRequestId: command.requestId,
            payload: { element: updatedElem }
          };
          this.notifyEvent(updatedEvent);
        }
        this.notifyState();
        return result;
      }

      case 'update_procedure': {
        const payload = command.payload as unknown as {
          elementId: UUID;
          edits: Array<Record<string, unknown>>;
        };
        this.applyMockProcedureEdits(payload.elementId, payload.edits);
        const current = this.state.elements.find((element) => element.id === payload.elementId);
        if (!current) throw new Error(`Procedure element not found: ${payload.elementId}`);
        const updated: ModElementSummary = {
          ...current,
          state: 'valid',
          updatedAt: new Date().toISOString()
        };
        this.state.elements = this.state.elements.map((element) =>
          element.id === updated.id ? updated : element
        );
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        this.updateWorkbenchCounts();
        const result: CommandResult = {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId,
          workspaceId, operation: 'update_procedure', status: 'committed', newRevision,
          recoveryPointId: `rec-${generateUUID().slice(0, 8)}`, task: null,
          data: { element: updated }, conflict: null, denial: null, diagnostics: []
        };
        const event: CoreEvent = {
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId,
          revision: newRevision, sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(),
          event: 'procedure_updated', causedByRequestId: command.requestId, payload: { element: updated }
        };
        this.notifyEvent(event);
        this.notifyState();
        return result;
      }

      case 'create_registry_entry':
      case 'update_registry_entry':
      case 'rename_registry_entry':
      case 'delete_registry_entry': {
        const payload = command.payload as unknown as {
          registry?: keyof NonNullable<WorkspaceRegistriesProjection['registries']>;
          entry?: Partial<RegistryEntry>;
          entryId?: UUID;
          newName?: string;
          changes?: FieldChange[];
        };
        let data: CommandResult['data'] = null;
        if (command.operation === 'create_registry_entry') {
          const registry = payload.registry;
          if (!registry || !payload.entry) throw new Error('Registry and entry are required.');
          const kind = registry === 'variables' ? 'variable' : registry === 'tags' ? 'tag' : registry === 'sounds' ? 'sound' : 'language_key';
          const entry = {
            ...payload.entry,
            id: generateUUID(),
            kind,
            support: { state: 'supported', reasonCode: 'REGISTRY_ENTRY_SUPPORTED' }
          } as RegistryEntry;
          this.mockRegistries[registry].push(entry);
          data = { entry };
        } else {
          const location = Object.entries(this.mockRegistries).find(([, entries]) =>
            entries.some((entry) => entry.id === payload.entryId)
          );
          if (!location) throw new Error(`Registry entry not found: ${payload.entryId}`);
          const [registry, entries] = location as [keyof typeof this.mockRegistries, RegistryEntry[]];
          const entry = entries.find((candidate) => candidate.id === payload.entryId)!;
          if (command.operation === 'update_registry_entry') {
            for (const change of payload.changes ?? []) {
              if (change.path === '/translations' && change.value && typeof change.value === 'object') {
                entry.translations = { ...(change.value as Record<string, string>) };
              }
            }
            data = { entry };
          } else if (command.operation === 'rename_registry_entry') {
            const oldName = entry.key ?? entry.name ?? '';
            if (registry === 'languageKeys') entry.key = payload.newName ?? entry.key;
            else entry.name = payload.newName ?? entry.name;
            data = { entry, oldName, changedElementIds: [] };
          } else {
            this.mockRegistries[registry] = entries.filter((candidate) => candidate.id !== payload.entryId);
            data = { entryId: payload.entryId, references: this.mockReferences(payload.entryId) };
          }
        }
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        const result: CommandResult = {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId,
          workspaceId, operation: command.operation, status: 'committed', newRevision,
          recoveryPointId: command.operation === 'create_registry_entry' ? null : `rec-${generateUUID().slice(0, 8)}`,
          task: null, data, conflict: null, denial: null, diagnostics: []
        };
        const event: CoreEvent = {
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId,
          revision: newRevision, sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(),
          event: 'registry_updated', causedByRequestId: command.requestId,
          payload: (data ?? {}) as Record<string, unknown>
        };
        this.notifyEvent(event);
        this.notifyState();
        return result;
      }

      case 'delete_mod_element': {
        const payload = command.payload as unknown as DeleteModElementPayload;
        const target = this.state.elements.find((e) => e.id === payload.elementId);
        this.state.elements = this.state.elements.filter((e) => e.id !== payload.elementId);
        if (this.state.workbench) {
          this.state.workbench.workspace.revision = newRevision;
        }
        this.updateWorkbenchCounts();

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'delete_mod_element',
          status: 'committed',
          newRevision,
          recoveryPointId: `rec-${generateUUID().slice(0, 8)}`,
          task: null,
          data: { elementId: payload.elementId },
          conflict: null,
          denial: null,
          diagnostics: []
        };

        const deletedEvent: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: newRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'mod_element_deleted',
          causedByRequestId: command.requestId,
          payload: {
            elementId: payload.elementId,
            name: target?.name ?? 'element'
          }
        };
        this.notifyEvent(deletedEvent);
        this.notifyState();
        return result;
      }

      case 'build_workspace':
      case 'generate_workspace':
      case 'export_workspace':
	  case 'validate_workspace':
	  case 'run_client':
	  case 'run_server':
	  case 'run_datagen':
      case 'prepare_game_tests':
      case 'run_gametest': {
		const taskId = generateUUID();
		const kind: TaskSummary['kind'] = command.operation === 'build_workspace' ? 'build'
          : command.operation === 'generate_workspace' ? 'generate'
          : command.operation === 'export_workspace' ? 'export'
          : command.operation === 'run_client' ? 'run_client'
          : command.operation === 'run_server' ? 'run_server'
          : command.operation === 'run_datagen' ? 'run_datagen'
          : command.operation === 'run_gametest' ? 'run_gametest'
          : command.operation === 'prepare_game_tests' ? 'prepare_game_tests'
          : 'validate';
        const task: TaskSummary = {
          id: taskId,
          kind,
          state: 'running',
          cancellable: true,
          progress: 0.05,
          stage: { key: 'task.starting', fallback: `Starting ${kind} task...` },
          startedAt: new Date().toISOString(),
          diagnostics: { error: 0, warning: 0, info: 0 }
        };

        this.state.tasks[taskId] = task;
        this.state.taskLogs[taskId] = [
          {
            sequence: 1,
            timestamp: new Date().toISOString(),
            level: 'info',
            text: `Initiating ${kind} workflow for Fabric 1.21.1...`
          }
        ];
        if (this.state.workbench) {
          this.state.workbench.activeTasks = [task];
        }

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: command.operation,
          status: 'accepted',
          newRevision: currentRevision,
          recoveryPointId: null,
          task,
          data: null,
          conflict: null,
          denial: null,
          diagnostics: []
        };

        // Emit task_started event
        const startEv: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: currentRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'task_started',
          causedByRequestId: command.requestId,
          payload: { task }
        };
        this.notifyEvent(startEv);
        this.notifyState();

        // Simulate progression
        const t1 = setTimeout(() => {
          task.progress = 0.5;
          task.stage = { key: 'task.compiling', fallback: 'Compiling Java sources & mixins...' };
          this.state.taskLogs[taskId].push({
            sequence: 2,
            timestamp: new Date().toISOString(),
            level: 'info',
            text: 'Compiling generated Java classes with JDK 25...'
          });
          const progEv: CoreEvent = {
            messageType: 'event',
            schemaVersion: '1.0',
            eventId: generateUUID(),
            workspaceId,
            revision: currentRevision,
            sequence: ++this.sequenceCounter,
            occurredAt: new Date().toISOString(),
            event: 'task_progressed',
            causedByRequestId: command.requestId,
            payload: { task: { ...task } }
          };
          this.notifyEvent(progEv);
          this.notifyState();
        }, 800);

        const t2 = setTimeout(() => {
          if (kind === 'prepare_game_tests') task.gameTestSetup = { state: 'configured', configurationPath: 'D:/MockWorkspace/copperbench-tests.json', starterScope: 'mod_loading_only' };
          if (kind === 'run_gametest') {
            task.sourceSnapshot = { sha256: 'a'.repeat(64), fileCount: 12, bytes: 2048, manifestPath: 'D:/MockWorkspace/source-manifest.json' };
            task.verification = { schemaVersion: '1.0', status: 'passed', reasonCode: 'GAMETEST_PASSED', discovered: 3,
              executed: 2, passed: 2, failed: 0, skipped: 1, frameworkTests: 1, acceptanceExecuted: 1, artifactSha256: 'b'.repeat(64),
              cases: [{ name: 'modLoads', className: 'MockFixture', status: 'passed', scope: 'acceptance' },
                { name: 'optional', className: 'MockFixture', status: 'skipped', scope: 'acceptance' },
                { name: 'minecraft:always_pass', className: 'minecraft:empty', status: 'passed', scope: 'framework' }] };
          }
          task.progress = 1.0;
          task.state = 'succeeded';
          task.cancellable = false;
          task.stage = { key: 'task.completed', fallback: `${kind.toUpperCase()} completed successfully.` };
          task.completedAt = new Date().toISOString();
          this.state.taskLogs[taskId].push({
            sequence: 3,
            timestamp: new Date().toISOString(),
            level: 'info',
            text: `Task ${kind} finished with 0 errors. Artifact ready.`
          });
          const doneEv: CoreEvent = {
            messageType: 'event',
            schemaVersion: '1.0',
            eventId: generateUUID(),
            workspaceId,
            revision: currentRevision,
            sequence: ++this.sequenceCounter,
            occurredAt: new Date().toISOString(),
            event: 'task_completed',
            causedByRequestId: command.requestId,
            payload: { task: { ...task } }
          };
          this.notifyEvent(doneEv);
          this.notifyState();
        }, 1600);

        this.timelineTimers.push(t1, t2);
        return result;
      }

      case 'publish_datagen_output': {
        const payload = command.payload as unknown as { taskId: UUID; manifestHash: string };
        const task = this.state.tasks[payload.taskId];
        const manifestHash = 'a'.repeat(64);
        if (!task || task.kind !== 'run_datagen' || task.state !== 'succeeded'
          || payload.manifestHash !== manifestHash || this.publishedDatagenTasks.has(payload.taskId)) {
          return {
            messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
            operation: 'publish_datagen_output', status: 'rejected', newRevision: currentRevision,
            recoveryPointId: null, task: null, data: null, conflict: null, denial: null,
            diagnostics: [{
              code: 'DATAGEN_PUBLISH_FAILED', severity: 'error',
              message: { key: 'diagnostic.datagen_publish_failed', fallback: 'Staged datagen output could not be published.' },
              path: '/taskId', recoverable: true, actions: []
            }]
          };
        }
        this.publishedDatagenTasks.add(payload.taskId);
        if (this.state.workbench) this.state.workbench.workspace.revision = newRevision;
        const preview: DatagenPreview = {
          taskId: payload.taskId,
          sourceRevision: currentRevision,
          currentRevision: newRevision,
          manifestHash,
          files: [{
            path: 'src/generated/resources/data/copper_trails/loot_tables/blocks/copper_marker.json',
            status: 'add', size: 284, sha256: 'b'.repeat(64)
          }],
          changeCount: 1,
          stale: false,
          published: true,
          canPublish: false,
          changedPaths: ['src/generated/resources/data/copper_trails/loot_tables/blocks/copper_marker.json']
        };
        const result: CommandResult = {
          messageType: 'command_result', schemaVersion: '1.0', requestId: command.requestId, workspaceId,
          operation: 'publish_datagen_output', status: 'committed', newRevision,
          recoveryPointId: `rec-${generateUUID().slice(0, 8)}`, task: null, data: preview,
          conflict: null, denial: null, diagnostics: []
        };
        this.notifyEvent({
          messageType: 'event', schemaVersion: '1.0', eventId: generateUUID(), workspaceId,
          revision: newRevision, sequence: ++this.sequenceCounter, occurredAt: new Date().toISOString(),
          event: 'datagen_published', causedByRequestId: command.requestId, payload: preview
        });
        this.notifyState();
        return result;
      }

      case 'cancel_task': {
        const payload = command.payload as unknown as CancelTaskPayload;
        const target = this.state.tasks[payload.taskId];
        if (target) {
          target.state = 'cancelled';
          target.cancellable = false;
          target.stage = { key: 'task.cancelled', fallback: 'Task cancelled by user.' };
          target.completedAt = new Date().toISOString();
          if (this.state.taskLogs[payload.taskId]) {
            this.state.taskLogs[payload.taskId].push({
              sequence: this.state.taskLogs[payload.taskId].length + 1,
              timestamp: new Date().toISOString(),
              level: 'warning',
              text: 'Process cancelled. Cleaning up Gradle runner locks...'
            });
          }
        }
        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'cancel_task',
          status: 'completed',
          newRevision: currentRevision,
          recoveryPointId: null,
          task: target ?? null,
          data: null,
          conflict: null,
          denial: null,
          diagnostics: []
        };
        if (target) {
          const cancelEv: CoreEvent = {
            messageType: 'event',
            schemaVersion: '1.0',
            eventId: generateUUID(),
            workspaceId,
            revision: currentRevision,
            sequence: ++this.sequenceCounter,
            occurredAt: new Date().toISOString(),
            event: 'task_completed',
            causedByRequestId: command.requestId,
            payload: { task: target }
          };
          this.notifyEvent(cancelEv);
        }
        this.notifyState();
        return result;
      }

      case 'create_recovery_point': {
        const payload = command.payload as unknown as CreateRecoveryPointPayload;
        const recoveryPoint: RecoveryPoint = {
          id: generateUUID().replaceAll('-', '').slice(0, 16),
          label: payload.label,
          actor: 'ui',
          taskId: '',
          createdAt: new Date().toISOString()
        };
        this.state.recoveryPoints = [recoveryPoint, ...this.state.recoveryPoints];
        this.state.currentRecoveryPointId = recoveryPoint.id;
        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'create_recovery_point',
          status: 'committed',
          newRevision: currentRevision,
          recoveryPointId: recoveryPoint.id,
          task: null,
          data: { recoveryPoint },
          conflict: null,
          denial: null,
          diagnostics: []
        };
        this.notifyState();
        return result;
      }

      case 'restore_recovery_point': {
        const payload = command.payload as unknown as RestoreRecoveryPointPayload;
        const changedPaths = this.state.historyComparison?.changes.map((change) => change.path) ?? [];
        this.state.currentRecoveryPointId = payload.recoveryPointId;
        if (this.state.workbench) {
          this.state.workbench.workspace.revision = newRevision;
          this.state.workbench.workspace.dirty = false;
        }
        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'restore_recovery_point',
          status: 'committed',
          newRevision,
          recoveryPointId: payload.recoveryPointId,
          task: null,
          data: { recoveryPointId: payload.recoveryPointId, changedPaths },
          conflict: null,
          denial: null,
          diagnostics: []
        };
        this.notifyState();
        return result;
      }

      case 'resolve_operation_approval': {
        const payload = command.payload as unknown as ResolveOperationApprovalPayload;
        this.state.operationApprovals = this.state.operationApprovals.filter(
          (approval) => approval.id !== payload.approvalId
        );
        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'resolve_operation_approval',
          status: 'completed',
          newRevision: currentRevision,
          recoveryPointId: null,
          task: null,
          data: { approvalId: payload.approvalId, decision: payload.decision },
          conflict: null,
          denial: null,
          diagnostics: []
        };
        this.notifyState();
        return result;
      }

      case 'create_workspace': {
        const payload = command.payload as unknown as CreateWorkspacePayload;
        const diagnostics: Diagnostic[] = [];
        if (!payload.userApproved) {
          diagnostics.push({
            code: 'USER_APPROVAL_REQUIRED',
            severity: 'error',
            message: {
              key: 'diagnostic.user_approval_required',
              fallback: '创建工作区会写入新文件夹，需要用户确认。'
            },
            path: null,
            recoverable: true,
            actions: []
          });
        } else {
          const MOD_ID = /^[a-z][a-z0-9_]{1,31}$/;
          const MOD_NAME = /^\S.{0,63}$/;
          const PACKAGE_NAME = /^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$/;
          if (!MOD_NAME.test(payload.modName)) {
            diagnostics.push({
              code: 'MOD_NAME_INVALID',
              severity: 'error',
              message: { key: 'diagnostic.mod_name_invalid', fallback: '模组名称无效。' },
              path: '/modName',
              recoverable: true,
              actions: []
            });
          }
          if (!MOD_ID.test(payload.modId)) {
            diagnostics.push({
              code: 'MOD_ID_INVALID',
              severity: 'error',
              message: { key: 'diagnostic.mod_id_invalid', fallback: '模组 ID 必须为 2-32 位小写字母、数字或下划线。' },
              path: '/modId',
              recoverable: true,
              actions: []
            });
          }
          const packageName = payload.packageName || `net.mcreator.${payload.modId.replaceAll(/[^a-z0-9_]/g, '')}`;
          if (!PACKAGE_NAME.test(packageName)) {
            diagnostics.push({
              code: 'PACKAGE_NAME_INVALID',
              severity: 'error',
              message: { key: 'diagnostic.package_name_invalid', fallback: 'Java 包名无效。' },
              path: '/packageName',
              recoverable: true,
              actions: []
            });
          }
          if (!payload.workspaceFolderPath || payload.workspaceFolderPath.trim().length === 0) {
            diagnostics.push({
              code: 'WORKSPACE_FOLDER_REQUIRED',
              severity: 'error',
              message: { key: 'diagnostic.workspace_folder_required', fallback: '必须提供工作区文件夹路径。' },
              path: '/workspaceFolderPath',
              recoverable: true,
              actions: []
            });
          }
        }
        if (diagnostics.length > 0) {
          const result: CommandResult = {
            messageType: 'command_result',
            schemaVersion: '1.0',
            requestId: command.requestId,
            workspaceId,
            operation: 'create_workspace',
            status: 'rejected',
            newRevision: currentRevision,
            recoveryPointId: null,
            task: null,
            data: null,
            conflict: null,
            denial: null,
            diagnostics
          };
          this.state.diagnostics = [...diagnostics];
          this.notifyState();
          return result;
        }

        const workspaceFile = `${payload.workspaceFolderPath.replace(/[/\\]+$/, '')}/${payload.modId}.mcreator`
          .replace(/\\/g, '/');
        const created: CommandResultData = {
          workspaceFile,
          generatorId: payload.generatorId,
          modId: payload.modId
        };
        // The browser preview cannot read the ZIP, so it reports one copied file and a clean content check.
        if (payload.importArchivePath) created.imported = {
          root: '', description: null, suggestedGeneratorId: payload.generatorId, supportedGeneratorIds: [payload.generatorId],
          namespaces: [payload.modId], suggestedModId: payload.modId, dataFiles: 1, packIcon: false, skipped: [],
          droppedMetadata: [], importedFiles: 1, formatSupported: true, contentIssues: []
        };
        const ev: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: currentRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'workspace_created',
          causedByRequestId: command.requestId,
          payload: { workspaceFile, generatorId: payload.generatorId, modId: payload.modId }
        };
        this.notifyEvent(ev);
        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'create_workspace',
          status: 'committed',
          newRevision: currentRevision,
          recoveryPointId: null,
          task: null,
          data: created,
          conflict: null,
          denial: null,
          diagnostics: []
        };
        this.notifyState();
        return result;
      }

      case 'execute_loader_migration': {
        const payload = command.payload as unknown as ExecuteLoaderMigrationPayload;
        if (!payload.userApproved) {
          const result: CommandResult = {
            messageType: 'command_result',
            schemaVersion: '1.0',
            requestId: command.requestId,
            workspaceId,
            operation: 'execute_loader_migration',
            status: 'rejected',
            newRevision: currentRevision,
            recoveryPointId: null,
            task: null,
            data: null,
            conflict: null,
            denial: null,
            diagnostics: [
              {
                code: 'MIGRATION_USER_CONFIRMATION_REQUIRED',
                severity: 'error',
                message: {
                  key: 'diagnostic.migration_confirmation_required',
                  fallback: '用户必须确认迁移差异后方可执行。'
                },
                path: null,
                recoverable: true,
                actions: []
              }
            ]
          };
          this.state.diagnostics = [...result.diagnostics];
          this.notifyState();
          return result;
        }

        const isSupported = payload.targetGeneratorId === 'neoforge-1.21.1';
        if (!isSupported) {
          const incompleteReport: MigrationReport = {
            kind: 'loader',
            sourceGeneratorId: this.state.workbench?.workspace.generator.id ?? 'fabric-1.21.1',
            targetGeneratorId: payload.targetGeneratorId,
            sourceHash: 'sha256-mock-hash-4421',
            targetDirectory: null,
            sourceUnchanged: true,
            complete: false,
            items: [
              {
                path: '/generator',
                name: 'generator',
                type: 'generator',
                disposition: 'blocked',
                reasonCode: payload.targetGeneratorId.includes('26.')
                  ? 'TRACK_GENERATE_READY'
                  : 'VERSION_TRACK_GENERATOR_MISSING',
                nextStep: 'Choose a first-party Fabric/NeoForge pair on the same Minecraft version.'
              }
            ],
            blockedCount: 1,
            lostCount: 0,
            manualCount: 0,
            semanticComparison: null
          };
          const result: CommandResult = {
            messageType: 'command_result',
            schemaVersion: '1.0',
            requestId: command.requestId,
            workspaceId,
            operation: 'execute_loader_migration',
            status: 'rejected',
            newRevision: currentRevision,
            recoveryPointId: null,
            task: null,
            data: incompleteReport,
            conflict: null,
            denial: null,
            diagnostics: [
              {
                code: 'MIGRATION_INCOMPLETE',
                severity: 'error',
                message: {
                  key: 'diagnostic.migration_incomplete',
                  fallback: 'The copy was created or previewed but is not a complete supported migration.'
                },
                path: null,
                recoverable: false,
                actions: []
              }
            ]
          };
          this.state.diagnostics = [...result.diagnostics];
          this.notifyState();
          return result;
        }

        const targetDirectory = `workspaces/${payload.outputName || 'workspace_neoforge_1_21_1'}`;
        const copyResult: MigrationReport = {
          kind: 'loader',
          sourceGeneratorId: this.state.workbench?.workspace.generator.id ?? 'fabric-1.21.1',
          targetGeneratorId: payload.targetGeneratorId,
          sourceHash: 'sha256-mock-hash-4421',
          targetDirectory,
          sourceUnchanged: true,
          complete: true,
          items: [
            {
              path: '/generator',
              name: 'generator',
              type: 'generator',
              disposition: 'supported',
              reasonCode: 'GENERATOR_SWITCH',
              nextStep: 'The target copy uses neoforge-1.21.1 as its single active generator.'
            },
            {
              path: '/elements/ruby_ore',
              name: 'ruby_ore',
              type: 'block',
              disposition: 'supported',
              reasonCode: 'COMMON_FIELDS_COPIED',
              nextStep: 'Common Java element fields copy without conversion.'
            },
            {
              path: '/elements/ruby_gem',
              name: 'ruby_gem',
              type: 'item',
              disposition: 'supported',
              reasonCode: 'COMMON_FIELDS_COPIED',
              nextStep: 'Common Java element fields copy without conversion.'
            },
            {
              path: '/elements/ruby_block_recipe',
              name: 'ruby_block_recipe',
              type: 'recipe',
              disposition: 'supported',
              reasonCode: 'COMMON_FIELDS_COPIED',
              nextStep: 'Common Java element fields copy without conversion.'
            },
            {
              path: '/elements/ruby_fire_handler',
              name: 'ruby_fire_handler',
              type: 'procedure',
              disposition: 'substitute',
              reasonCode: 'LOADER_EVENT_SUBSTITUTED',
              nextStep: 'Fabric event listener replaced with equivalent NeoForge subscriber.'
            },
            {
              path: '/elements/ruby_aura_particle',
              name: 'ruby_aura_particle',
              type: 'procedure',
              disposition: 'manual',
              reasonCode: 'LOADER_EXCLUSIVE_FIELDS_PRESERVED',
              nextStep: 'Loader-exclusive fields were copied unchanged and need review in the target generator.'
            }
          ],
          blockedCount: 0,
          lostCount: 0,
          manualCount: 1,
          semanticComparison: {
            generatorChanged: true,
            workspaceMetadataPreserved: true,
            preservedElementCount: 5,
            changedElementCount: 0,
            addedElementCount: 0,
            removedElementCount: 0,
            changes: [
              {
                path: '/generator',
                name: 'fabric-1.21.1 -> neoforge-1.21.1',
                type: 'generator',
                change: 'changed'
              }
            ]
          }
        };

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'execute_loader_migration',
          status: 'committed',
          newRevision,
          recoveryPointId: `rec-${generateUUID().slice(0, 8)}`,
          task: null,
          data: copyResult,
          conflict: null,
          denial: null,
          diagnostics: [
            {
              code: 'LOADER_EXCLUSIVE_FIELDS_PRESERVED',
              severity: 'warning',
              message: {
                key: 'diagnostic.migration_item_review',
                fallback: '{name} requires migration review: {nextStep}',
                args: {
                  name: 'copper_lamp',
                  type: 'block',
                  disposition: 'manual',
                  reasonCode: 'LOADER_EXCLUSIVE_FIELDS_PRESERVED',
                  nextStep: 'Loader-exclusive fields were copied unchanged and need review in the target generator.'
                }
              },
              path: '/elements/22222222-2222-4222-8222-222222222221',
              elementId: '22222222-2222-4222-8222-222222222221',
              recoverable: true,
              actions: [
                {
                  id: 'open_migration_element',
                  label: { key: 'action.open_element', fallback: 'Open element', args: {} },
                  kind: 'open_field',
                  target: null
                }
              ]
            }
          ]
        };

        if (this.state.workbench) {
          this.state.workbench.workspace.revision = newRevision;
        }

        const ev: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: newRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'loader_migration_executed',
          causedByRequestId: command.requestId,
          payload: copyResult
        };
        this.notifyEvent(ev);
        this.notifyState();
        return result;
      }

      case 'import_upstream_workspace': {
        const payload = command.payload as unknown as ImportUpstreamWorkspacePayload;
        const profile = this.state.workbench?.permission.profile ?? 'workspace';
        if (profile !== 'full_access') {
          const result: CommandResult = {
            messageType: 'command_result',
            schemaVersion: '1.0',
            requestId: command.requestId,
            workspaceId,
            operation: 'import_upstream_workspace',
            status: 'rejected',
            newRevision: currentRevision,
            recoveryPointId: null,
            task: null,
            data: null,
            conflict: null,
            denial: {
              currentProfile: profile,
              requiredProfile: 'full_access',
              approvalRequired: false,
              protectedOperation: true
            },
            diagnostics: [
              {
                code: 'PERMISSION_DENIED',
                severity: 'error',
                message: {
                  key: 'diagnostic.permission_denied',
                  fallback: '迁入上游工作区需要桌面 Full Access 权限。'
                },
                path: null,
                recoverable: false,
                actions: []
              }
            ]
          };
          this.state.viewportState = 'permission_denied';
          this.notifyState();
          return result;
        }

        if (!payload.userApproved) {
          const result: CommandResult = {
            messageType: 'command_result',
            schemaVersion: '1.0',
            requestId: command.requestId,
            workspaceId,
            operation: 'import_upstream_workspace',
            status: 'rejected',
            newRevision: currentRevision,
            recoveryPointId: null,
            task: null,
            data: null,
            conflict: null,
            denial: {
              currentProfile: 'full_access',
              requiredProfile: 'full_access',
              approvalRequired: true,
              protectedOperation: true
            },
            diagnostics: [
              {
                code: 'USER_APPROVAL_REQUIRED',
                severity: 'error',
                message: {
                  key: 'diagnostic.user_approval_required',
                  fallback: 'Importing an upstream workspace copies it and requires confirmation.'
                },
                path: null,
                recoverable: true,
                actions: []
              }
            ]
          };
          this.notifyState();
          return result;
        }

        const targetDirectory = `workspaces/${payload.outputName || 'workspace_imported_copy'}`;
        const copyResult: MigrationReport = {
          kind: 'upstream_import',
          sourceGeneratorId: 'mcreator-2024.2-fabric',
          targetGeneratorId: 'fabric-1.21.1',
          sourceHash: 'sha256-upstream-hash-7711',
          targetDirectory,
          sourceUnchanged: true,
          complete: true,
          items: [
            {
              path: '/workspace.mcreator',
              name: 'workspace',
              type: 'workspace',
              disposition: 'supported',
              reasonCode: 'UPSTREAM_WORKSPACE_COPIED',
              nextStep: 'The upstream workspace is copied; the source directory is left untouched.'
            },
            {
              path: '/workspaceSettings/currentGenerator',
              name: 'generator',
              type: 'generator',
              disposition: 'supported',
              reasonCode: 'GENERATOR_PRESERVED',
              nextStep: 'The original generator identifier is preserved in the copy.'
            },
            {
              path: '/elements/copper_sword',
              name: 'copper_sword',
              type: 'item',
              disposition: 'supported',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            },
            {
              path: '/elements/copper_block',
              name: 'copper_block',
              type: 'block',
              disposition: 'supported',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            },
            {
              path: '/elements/copper_pickaxe_recipe',
              name: 'copper_pickaxe_recipe',
              type: 'recipe',
              disposition: 'supported',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            },
            {
              path: '/elements/copper_strike_proc',
              name: 'copper_strike_proc',
              type: 'procedure',
              disposition: 'substitute',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            }
          ],
          blockedCount: 0,
          lostCount: 0,
          manualCount: 0,
          semanticComparison: null
        };

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'import_upstream_workspace',
          status: 'committed',
          newRevision,
          recoveryPointId: `rec-${generateUUID().slice(0, 8)}`,
          task: null,
          data: copyResult,
          conflict: null,
          denial: null,
          diagnostics: []
        };

        if (this.state.workbench) {
          this.state.workbench.workspace.revision = newRevision;
        }

        const ev: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: newRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'upstream_workspace_imported',
          causedByRequestId: command.requestId,
          payload: copyResult
        };
        this.notifyEvent(ev);
        this.notifyState();
        return result;
      }

      case 'create_publish_batch': {
        const payload = command.payload as unknown as CreatePublishBatchPayload;
        const newBatch: PublishBatch = {
          id: generateUUID(),
          name: payload.name,
          sourceDirectory: payload.sourceDirectory,
          outputPath: payload.output,
          sha256: '9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08',
          assetCount: 18,
          createdAt: new Date().toISOString(),
          assets: [
            'assets/mod/models/item/ruby.json',
            'assets/mod/textures/item/ruby.png'
          ]
        };
        this.state.publishBatches = [newBatch, ...this.state.publishBatches];

        const resultData: PublishBatchResultPayload = {
          complete: true,
          batch: newBatch
        };

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'create_publish_batch',
          status: 'committed',
          newRevision,
          recoveryPointId: null,
          task: null,
          data: resultData,
          conflict: null,
          denial: null,
          diagnostics: []
        };

        const ev: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: newRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'publish_batch_created',
          causedByRequestId: command.requestId,
          payload: resultData
        };
        this.notifyEvent(ev);
        this.notifyState();
        return result;
      }

      case 'prepare_resource_pack_client': {
        const payload = command.payload as unknown as PrepareResourcePackClientPayload;
        const preparation: ClientLoadPreparation = {
          zipRelativePath: `run/resourcepacks/${payload.zipFileName}`,
          sha256: '9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08',
          packFormat: 48,
          optionsRelativePath: 'run/options.txt',
          readyForClient: true,
          clientLaunched: false,
          complete: true
        };

        const result: CommandResult = {
          messageType: 'command_result',
          schemaVersion: '1.0',
          requestId: command.requestId,
          workspaceId,
          operation: 'prepare_resource_pack_client',
          status: 'committed',
          newRevision: currentRevision,
          recoveryPointId: null,
          task: null,
          data: preparation,
          conflict: null,
          denial: null,
          diagnostics: []
        };

        const ev: CoreEvent = {
          messageType: 'event',
          schemaVersion: '1.0',
          eventId: generateUUID(),
          workspaceId,
          revision: currentRevision,
          sequence: ++this.sequenceCounter,
          occurredAt: new Date().toISOString(),
          event: 'resource_pack_client_prepared',
          causedByRequestId: command.requestId,
          payload: preparation
        };
        this.notifyEvent(ev);
        this.notifyState();
        return result;
      }

      default:
        throw new Error(`Unsupported operation: ${command.operation}`);
    }
  }

  public async sendQuery<T>(query: Query): Promise<QueryResult<T>> {
    const revision = this.state.workbench?.workspace.revision ?? 42;
    const workspaceId = this.state.workbench?.workspace.id ?? '11111111-1111-4111-8111-111111111111';

    let data: unknown = null;
    switch (query.operation) {
      case 'list_workspace_files': {
        const payload = query.payload as { search?: string; offset?: number; limit?: number };
        const files = [...this.sourceFiles.values()].filter(file => file.relativePath.toLowerCase().includes((payload.search ?? '').toLowerCase()))
          .sort((a, b) => a.relativePath.localeCompare(b.relativePath));
        const offset = Math.max(0, payload.offset ?? 0), limit = Math.min(200, Math.max(1, payload.limit ?? 200));
        data = { files: files.slice(offset, offset + limit).map(({ content: _content, sha256: _hash, ...file }) => file), total: files.length,
          nextOffset: offset + limit < files.length ? offset + limit : null, truncated: false, maxFileBytes: 1048576 };
        break;
      }
      case 'read_workspace_file': {
        const path = (query.payload as { relativePath: string }).relativePath;
        const file = this.sourceFiles.get(path);
        if (!file) return { messageType: 'query_result', schemaVersion: '1.0', requestId: query.requestId,
          workspaceId, operation: query.operation, status: 'failed', revision, data: null as T,
          diagnostics: [{ code: 'WORKSPACE_SOURCE_NOT_FOUND', severity: 'error', message: { key: 'diagnostic.workspace_source_not_found', fallback: 'File not found.' }, path, recoverable: true, actions: [] }] };
        data = { ...file, sha256: await sourceHash(file.content) };
        break;
      }
      case 'get_workspace_source_index': data = structuredClone(sourceIndexFixture); break;
      case 'list_task_authorizations': data = { schemaVersion: '1.0', authorizations: this.taskAuthorizations.map(item => ({ ...item })) }; break;
      case 'get_workspace_environment': data = { execution: { workspaceRoot: 'D:/MockWorkspace' } }; break;
      case 'get_blockbench_environment': {
        const payload = query.payload as { probeMcp?: boolean; endpoint?: string };
        data = {
          editor: { state: 'unavailable', available: false },
          mcp: { state: payload.probeMcp ? 'preview_unavailable' : 'not_checked', endpoint: String(payload.endpoint ?? 'http://127.0.0.1:3000/bb-mcp') },
          managedModelingTasksAvailable: false, workflow: 'external_agent_two_servers'
        };
        break;
      }
      case 'list_blockbench_tasks': data = { tasks: [] }; break;
      case 'get_workbench':
        data = this.state.workbench;
        break;
      case 'get_workspace_health': {
        const references = this.mockReferences();
        const assets = mockAssetProjection();
        const healthDiagnostics = [...references.diagnostics, ...assets.diagnostics];
        const elementCounts = this.state.workbench?.elementCounts ?? {
          total: this.state.elements.length,
          valid: this.state.elements.filter((element) => element.state === 'valid').length,
          invalid: this.state.elements.filter((element) => element.state === 'invalid').length,
          draft: this.state.elements.filter((element) => element.state === 'draft').length,
          unsupported: this.state.elements.filter((element) => element.state === 'unsupported').length
        };
        data = {
          revision,
          elements: elementCounts,
          diagnostics: {
            total: healthDiagnostics.length,
            error: healthDiagnostics.filter((diagnostic) => diagnostic.severity === 'error').length,
            warning: healthDiagnostics.filter((diagnostic) => diagnostic.severity === 'warning').length,
            info: healthDiagnostics.filter((diagnostic) => diagnostic.severity === 'info').length
          },
          references: {
            edgeCount: references.stats.edgeCount,
            danglingCount: references.diagnostics.length,
            diagnostics: references.diagnostics
          },
          assets: {
            indexed: true,
            summary: assets.health,
            diagnostics: assets.diagnostics
          },
          generator: {
            generator: this.state.workbench?.workspace.generator ?? {
              id: 'fabric-1.21.1', loader: 'fabric', minecraftVersion: '1.21.1',
              displayName: 'Fabric 1.21.1', state: 'ready'
            },
            status: 'supported',
            reasonCode: 'TRACK_SUPPORTED',
            generatable: true
          },
          risk: {
            loaderMigration: {
              requiresUserApproval: true,
              copyOnly: true,
              availableTargetGeneratorIds: ['neoforge-1.21.1'],
              availableTargetCount: 1
            },
            aiBatchChanges: {
              reviewModel: 'workspace_plan',
              maxOperations: 100,
              highImpactOperationThreshold: 5,
              highImpactObjectThreshold: 5
            }
          },
          tasks: {
            activeCount: this.state.workbench?.activeTasks.length ?? 0,
            recentFailureScope: 'current_session',
            recentFailed: []
          },
          recovery: {
            available: true,
            recoveryPointCount: 3,
            currentRecoveryPointId: null,
            currentStateMatchesRecoveryPoint: false
          }
        };
        break;
      }
      case 'list_mod_elements':
        data = {
          items: this.state.elements,
          page: 1,
          pageSize: 50,
          total: this.state.elements.length,
          nextCursor: null,
          availableTypes: ['block', 'item', 'recipe', 'procedure', 'function', 'loottable', 'achievement', 'armor', 'armortrim', 'tool', 'itemextension', 'attribute', 'bannerpattern', 'command', 'damagetype', 'enchantment', 'gamerule', 'keybind', 'painting', 'particle', 'potion', 'potioneffect', 'tab', 'villagerprofession', 'villagertrade', 'biome', 'dimension', 'feature', 'fluid', 'plant', 'structure', 'livingentity', 'specialentity', 'projectile', 'gui', 'overlay', 'code']
        };
        break;
      case 'get_procedure_editor': {
        const elementId = (query.payload as { elementId?: UUID })?.elementId;
        data = elementId ? this.mockProcedureProjection(elementId) : null;
        break;
      }
      case 'preview_procedure_change': {
        const payload = query.payload as { elementId?: UUID; edits?: Array<Record<string, unknown>> };
        if (!payload.elementId) {
          data = null;
          break;
        }
        const original = this.getMockProcedure(payload.elementId);
        const candidate = this.applyMockProcedureEdits(payload.elementId, payload.edits ?? []);
        this.procedureIrs.set(payload.elementId, original);
        const diagnostics = candidate.nodes.flatMap((node) => {
          if (node.type !== 'call_procedure' || String(node.fields.procedureId ?? '').trim()) return [];
          const path = `/elements/${payload.elementId}/procedureIr/nodes/${node.id}/ports/procedureId`;
          return [{
            code: 'PROCEDURE_CALL_TARGET_REQUIRED',
            severity: 'error' as const,
            message: {
              key: 'diagnostic.procedure_call_target_required',
              fallback: 'Procedure call target is required.'
            },
            path,
            elementId: payload.elementId,
            recoverable: true,
            actions: [{
              id: 'open_procedure_node',
              label: { key: 'action.open_procedure_node', fallback: 'Locate node' },
              kind: 'open_procedure_node' as const,
              target: node.id,
              payload: { nodeId: node.id, port: 'procedureId' }
            }]
          }];
        });
        data = {
          elementId: payload.elementId,
          baseRevision: revision,
          canSaveDraft: true,
          canGenerate: diagnostics.length === 0,
          candidateIr: candidate,
          sourcePreview: `// Read-only Procedure IR preview\ntrigger ${candidate.trigger}`,
          diagnostics,
          changedPaths: [`/elements/${payload.elementId}/procedureIr`, `/elements/${payload.elementId}/procedurexml`]
        };
        break;
      }
      case 'get_workspace_references': {
        const target = (query.payload as { target?: string })?.target ?? '';
        data = this.mockReferences(target);
        break;
      }
      case 'list_workspace_registries': {
        const languages = new Set<string>();
        this.mockRegistries.languageKeys.forEach((entry) =>
          Object.keys(entry.translations ?? {}).forEach((language) => languages.add(language))
        );
        let missingTranslationCount = 0;
        this.mockRegistries.languageKeys.forEach((entry) =>
          languages.forEach((language) => {
            if (!String(entry.translations?.[language] ?? '').trim()) missingTranslationCount++;
          })
        );
        data = {
          registries: {
            variables: [...this.mockRegistries.variables],
            tags: [...this.mockRegistries.tags],
            languageKeys: [...this.mockRegistries.languageKeys],
            sounds: [...this.mockRegistries.sounds]
          },
          variables: [...this.mockRegistries.variables],
          tags: [...this.mockRegistries.tags],
          languageKeys: [...this.mockRegistries.languageKeys],
          languageStats: {
            keyCount: this.mockRegistries.languageKeys.length,
            languageCount: languages.size,
            missingTranslationCount,
            duplicateKeyCount: 0
          },
          stableIds: true,
          referenceAwareRename: true
        } satisfies WorkspaceRegistriesProjection;
        break;
      }
      case 'preview_registry_rename': {
        const payload = query.payload as { entryId?: UUID; newName?: string };
        const location = Object.entries(this.mockRegistries).find(([, entries]) =>
          entries.some((entry) => entry.id === payload.entryId)
        );
        const entry = location?.[1].find((candidate) => candidate.id === payload.entryId);
        const impactedElementCount = entry ? Array.from(this.procedureIrs.values()).filter((ir) =>
          ir.nodes.some((node) => (node.type === 'variables_get_number' || node.type === 'variables_set_number')
            && String(node.fields.VAR ?? '') === entry.name)).length : 0;
        data = entry ? {
          entryId: entry.id,
          registry: location?.[0],
          oldName: entry.key ?? entry.name,
          newName: payload.newName,
          references: this.mockReferences(entry.id),
          impactedElementCount,
          canApply: true
        } : null;
        break;
      }
      case 'plan_procedure_refactor': {
        const payload = query.payload as unknown as {
          kind?: 'extract_node' | 'replace_call_target' | 'replace_resource_target';
          expectedRevision?: number;
          idempotencyKey?: string;
          elementId?: UUID;
          nodeId?: UUID;
          newProcedureName?: string;
          sourceProcedureId?: UUID;
          targetProcedureId?: UUID;
          sourceResource?: string;
          targetResource?: string;
        };
        const operations: WorkspacePlan['operations'] = [];
        const semanticDiff: Record<string, unknown>[] = [];
        const changedPaths: string[] = [];
        if (payload.kind === 'extract_node' && payload.elementId && payload.nodeId && payload.newProcedureName) {
          const sourceIr = this.getMockProcedure(payload.elementId);
          const selected = sourceIr.nodes.find((node) => node.id === payload.nodeId);
          if (selected) {
            const plannedId = generateUUID();
            const triggerId = generateUUID();
            const cloneId = generateUUID();
            const extractedIr: ProcedureIr = {
              schemaVersion: '1.0', trigger: 'no_ext_trigger',
              nodes: [
                { id: triggerId, type: 'event_trigger', kind: 'statement', x: 40, y: 40,
                  fields: { trigger: 'no_ext_trigger' }, inputs: {}, next: cloneId, unknown: false },
                { ...selected, id: cloneId, inputs: {}, next: null, fields: { ...selected.fields }, unknown: false }
              ],
              dependencies: []
            };
            operations.push({
              operation: 'create_mod_element', plannedId,
              payload: { elementType: 'procedure', name: payload.newProcedureName, initialValues: { procedureIr: extractedIr } }
            });
            operations.push({
              operation: 'update_procedure',
              payload: {
                elementId: payload.elementId,
                edits: [{
                  operation: 'replace_node', nodeId: payload.nodeId,
                  node: { ...selected, type: 'call_procedure', kind: 'statement', inputs: {},
                    fields: { procedureId: payload.newProcedureName, procedure: payload.newProcedureName }, unknown: false }
                }]
              }
            });
            semanticDiff.push({ kind: 'element_created', elementId: plannedId, type: 'procedure', name: payload.newProcedureName });
            semanticDiff.push({ kind: 'element_updated', elementId: payload.elementId, type: 'procedure' });
            changedPaths.push(`/elements/${plannedId}`, `/elements/${payload.elementId}`);
          }
        } else if (payload.kind === 'replace_call_target' && payload.sourceProcedureId && payload.targetProcedureId) {
          const source = this.state.elements.find((candidate) => candidate.id === payload.sourceProcedureId);
          const target = this.state.elements.find((candidate) => candidate.id === payload.targetProcedureId);
          if (source && target) {
            for (const [elementId, ir] of this.procedureIrs.entries()) {
              const edits = ir.nodes.filter((node) => node.type === 'call_procedure'
                && [source.id, source.name, source.displayName].includes(String(node.fields.procedureId ?? node.fields.procedure ?? '')))
                .map((node) => ({ operation: 'update_node', nodeId: node.id,
                  fields: { ...node.fields, procedureId: target.id, procedure: target.name } }));
              if (!edits.length) continue;
              operations.push({ operation: 'update_procedure', payload: { elementId, edits } });
              semanticDiff.push({ kind: 'element_updated', elementId, type: 'procedure' });
              changedPaths.push(`/elements/${elementId}`);
            }
          }
        } else if (payload.kind === 'replace_resource_target' && payload.sourceResource && payload.targetResource) {
          for (const [elementId, ir] of this.procedureIrs.entries()) {
            const edits = ir.nodes.filter((node) => (node.type === 'mcitem_all' || node.type === 'mcitem_allblocks')
              && String(node.fields.value ?? '') === payload.sourceResource)
              .map((node) => ({ operation: 'update_node', nodeId: node.id,
                fields: { ...node.fields, value: payload.targetResource } }));
            if (!edits.length) continue;
            operations.push({ operation: 'update_procedure', payload: { elementId, edits } });
            const element = this.state.elements.find((candidate) => candidate.id === elementId);
            semanticDiff.push({ kind: 'element_updated', elementId, type: 'procedure', name: element?.name ?? elementId,
              displayName: element?.displayName ?? elementId, changedProperties: ['/values/procedureIr', '/values/procedurexml'] });
            changedPaths.push(`/elements/${elementId}`);
          }
        }
        const review = this.mockPlanReview(operations, semanticDiff, Array.from(new Set(changedPaths)));
        data = {
          schemaVersion: '1.0',
          workspaceId: this.state.workbench?.workspace.id ?? query.workspaceId,
          baseRevision: payload.expectedRevision ?? revision,
          idempotencyKey: payload.idempotencyKey ?? generateUUID(),
          requireRecoveryPoint: true,
          operations,
          operationCount: operations.length,
          targetDigest: 'mock-procedure-refactor-digest',
          semanticDiff,
          changedPaths: Array.from(new Set(changedPaths)),
          review,
          permission: { currentProfile: this.state.workbench?.permission.profile ?? 'workspace', requiredProfile: 'workspace', allowed: true },
          safety: { requiresRecoveryPoint: true, recoveryPointAvailable: true, ready: operations.length > 0 },
          planId: `mock-refactor-${generateUUID()}`,
          planToken: 'mock-plan-token'
        } satisfies WorkspacePlan;
        break;
      }
      case 'plan_workspace_changes': {
        const payload = query.payload as unknown as {
          expectedRevision?: number;
          idempotencyKey?: string;
          requireRecoveryPoint?: boolean;
          operations?: WorkspacePlan['operations'];
        };
        const operations = payload.operations ?? [];
        const changedPaths: string[] = [];
        const semanticDiff: Record<string, unknown>[] = [];
        for (const step of operations) {
          if (step.operation === 'update_mod_element') {
            const elementId = String(step.payload.elementId ?? '');
            const element = this.state.elements.find((candidate) => candidate.id === elementId);
            const changes = Array.isArray(step.payload.changes)
              ? step.payload.changes as Array<{ path?: unknown; value?: unknown }>
              : [];
            const paths = changes.map((change) => String(change.path ?? '')).filter(Boolean);
            changedPaths.push(...paths.map((path) => `/elements/${elementId}${path}`));
            semanticDiff.push({
              kind: 'element_updated', elementId, type: element?.type ?? 'item',
              name: element?.name ?? elementId, displayName: element?.displayName ?? elementId,
              changedProperties: paths.map((path) => `/values${path}`)
            });
            continue;
          }
          if (step.operation !== 'rename_registry_entry') continue;
          const entryId = String(step.payload.entryId ?? '');
          const entry = this.mockRegistries.variables.find((candidate) => candidate.id === entryId);
          if (!entry) continue;
          changedPaths.push('/registries/variables');
          semanticDiff.push({
            kind: 'registry_updated', registry: 'variables',
            beforeCount: this.mockRegistries.variables.length, afterCount: this.mockRegistries.variables.length
          });
          for (const [elementId, ir] of this.procedureIrs.entries()) {
            if (ir.nodes.some((node) => (node.type === 'variables_get_number' || node.type === 'variables_set_number')
                && String(node.fields.VAR ?? '') === entry.name)) {
              changedPaths.push(`/elements/${elementId}`);
              const element = this.state.elements.find((candidate) => candidate.id === elementId);
              semanticDiff.push({ kind: 'element_updated', elementId, type: 'procedure', name: element?.name ?? elementId });
            }
          }
        }
        const requireRecoveryPoint = payload.requireRecoveryPoint ?? false;
        const uniqueChangedPaths = Array.from(new Set(changedPaths));
        const review = this.mockPlanReview(operations, semanticDiff, uniqueChangedPaths);
        data = {
          schemaVersion: '1.0',
          workspaceId: this.state.workbench?.workspace.id ?? query.workspaceId,
          baseRevision: payload.expectedRevision ?? revision,
          idempotencyKey: payload.idempotencyKey ?? generateUUID(),
          requireRecoveryPoint,
          operations,
          operationCount: operations.length,
          targetDigest: 'mock-target-digest',
          semanticDiff,
          changedPaths: uniqueChangedPaths,
          review,
          permission: {
            currentProfile: this.state.workbench?.permission.profile ?? 'workspace',
            requiredProfile: 'workspace', allowed: true
          },
          safety: { requiresRecoveryPoint: requireRecoveryPoint, recoveryPointAvailable: true, ready: true },
          planId: `mock-plan-${generateUUID()}`,
          planToken: 'mock-plan-token'
        } satisfies WorkspacePlan;
        break;
      }
      case 'list_assets': {
        const projection = mockAssetProjection();
        data = { ...projection, assets: projection.assets.filter((asset) => !mockDeletedAssetIds.has(asset.id)) };
        break;
      }
      case 'preview_asset_delete': {
        const payload = query.payload as { assetIds?: string[] };
        const projection = mockAssetProjection();
        const selected = (payload.assetIds ?? []).map((id) => projection.assets.find((asset) => asset.id === id)).filter(Boolean) as typeof projection.assets;
        // The fixture model uses the lamp texture, so deleting that texture alone breaks one reference.
        const affectedReferences = selected.some((asset) => asset.relativePath.endsWith('textures/block/copper_lamp.png'))
          && !selected.some((asset) => asset.relativePath === ASSET_FIXTURES[0].path)
          ? [{ sourceAssetId: ASSET_FIXTURES[0].id, sourcePath: ASSET_FIXTURES[0].path, sourcePointer: '/textures/0/path',
            rawValue: '../../textures/block/copper_lamp.png', targetPath: 'assets/coppertrails/textures/block/copper_lamp.png' }] : [];
        const allCandidates = selected.every((asset) => asset.health.safeUnused);
        const requiresReferenceConfirmation = !allCandidates || affectedReferences.length > 0;
        data = {
          entries: selected.map((asset) => ({ assetId: asset.id, relativePath: asset.relativePath, sha256: asset.sha256,
            category: asset.category, size: asset.size, inboundReferences: asset.health.inboundCount,
            workspaceReferenceCount: asset.health.workspaceReferenceCount, safeUnused: asset.health.safeUnused, issueCodes: [] })),
          affectedReferences, canApply: selected.length > 0, requiresReferenceConfirmation,
          issueCodes: [...(affectedReferences.length ? ['ASSET_DELETE_BREAKS_REFERENCES'] : []), ...(allCandidates ? [] : ['ASSET_DELETE_USAGE_NOT_ASSESSED'])],
          deleteCount: selected.length, totalSize: selected.reduce((sum, asset) => sum + asset.size, 0),
          planToken: `mock-delete::${requiresReferenceConfirmation ? 'confirm' : 'clean'}::${selected.map((asset) => asset.id).join(',')}`,
          expiresAt: new Date(Date.now() + 10 * 60 * 1000).toISOString()
        };
        break;
      }
      case 'preview_asset_import': {
        const payload = query.payload as { sourceGrantId?: string; targetRelativePath?: string };
        const target = payload.targetRelativePath ?? 'assets/coppertrails/textures/imported/imported_texture.png';
        const existing = mockAssetProjection().assets.find((asset) => asset.relativePath === target);
        const conflict: AssetImportPreview['conflict'] = existing ? 'REPLACE' : 'CREATE';
        data = {
          sourceFileName: 'imported_texture.png',
          sourceSize: 1536,
          sourceSha256: 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
          sourceMediaType: 'image/png',
          category: 'TEXTURE',
          targetRelativePath: target,
          conflict,
          targetSha256: existing?.sha256 ?? null,
          duplicatePaths: [],
          canApply: true,
          issueCodes: existing ? ['ASSET_IMPORT_TARGET_WILL_REPLACE'] : [],
          planToken: `mock-asset-plan-${conflict}`,
          expiresAt: new Date(Date.now() + 10 * 60 * 1000).toISOString(),
          requiresReplacementConfirmation: Boolean(existing)
        } satisfies AssetImportPreview;
        break;
      }
      case 'preview_asset_import_batch': {
        const payload = query.payload as { items?: { sourceGrantId: string; targetRelativePath: string }[] };
        const projection = mockAssetProjection();
        const requests = payload.items ?? [];
        const batchItems = requests.map((request) => {
          const existing = projection.assets.find((asset) => asset.relativePath === request.targetRelativePath);
          return {
            sourceFileName: request.sourceGrantId.endsWith('2') ? 'batch_icon.png' : 'batch_texture.png',
            sourceSize: request.sourceGrantId.endsWith('2') ? 4096 : 2048,
            sourceSha256: `${request.sourceGrantId.endsWith('2') ? 'b' : 'a'}`.repeat(64),
            sourceMediaType: 'image/png',
            category: 'TEXTURE' as const,
            targetRelativePath: request.targetRelativePath,
            conflict: existing ? 'REPLACE' as const : 'CREATE' as const,
            targetSha256: existing?.sha256 ?? null,
            duplicatePaths: [],
            canApply: true,
            issueCodes: existing ? ['ASSET_IMPORT_TARGET_WILL_REPLACE'] : []
          };
        });
        const targets = batchItems.map((item) => item.targetRelativePath.toLowerCase());
        const targetConflict = new Set(targets).size !== targets.length;
        const replaceCount = batchItems.filter((item) => item.conflict === 'REPLACE').length;
        data = {
          items: batchItems,
          createCount: batchItems.length - replaceCount,
          replaceCount,
          identicalCount: 0,
          changedCount: batchItems.length,
          canApply: batchItems.length > 0 && !targetConflict,
          issueCodes: targetConflict ? ['ASSET_IMPORT_BATCH_TARGET_CONFLICT'] : [],
          planToken: `mock-asset-batch-plan::replace-${replaceCount}`,
          expiresAt: new Date(Date.now() + 10 * 60 * 1000).toISOString(),
          requiresReplacementConfirmation: replaceCount > 0
        } satisfies AssetImportBatchPreview;
        break;
      }
      case 'preview_asset_move': {
        const payload = query.payload as { sourceAssetId?: string; targetRelativePath?: string };
        const projection = mockAssetProjection();
        const source = projection.assets.find((asset) => asset.id === payload.sourceAssetId) ?? projection.assets[1];
        const target = payload.targetRelativePath ?? source.relativePath;
        const unchanged = target === source.relativePath;
        const sourceName = source.relativePath.split('/').pop() ?? source.relativePath;
        const targetName = target.split('/').pop() ?? target;
        const oldStem = sourceName.replace(/\.[^.]+$/, '');
        const newStem = targetName.replace(/\.[^.]+$/, '');
        data = {
          sourceAssetId: source.id,
          sourceRelativePath: source.relativePath,
          sourceSha256: source.sha256,
          category: source.category,
          targetRelativePath: target,
          targetAssetId: `asset:moved-${targetName}`,
          referenceCount: source.category === 'TEXTURE' ? 1 : 0,
          rewrites: source.category === 'TEXTURE' ? [{
            sourceAssetId: ASSET_FIXTURES[0].id,
            sourcePath: ASSET_FIXTURES[0].path,
            sourceSha256: 'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb',
            sourcePointer: '/textures/all',
            oldRawValue: `coppertrails:block/${oldStem}`,
            newRawValue: `coppertrails:block/${newStem}`,
            kind: 'RESOURCE_ID'
          }] : [],
          canApply: !unchanged,
          issueCodes: unchanged ? ['ASSET_MOVE_TARGET_UNCHANGED'] : [],
          planToken: `mock-asset-move::${encodeURIComponent(target)}`,
          expiresAt: new Date(Date.now() + 10 * 60 * 1000).toISOString()
        } satisfies AssetMovePreview;
        break;
      }
      case 'get_version_tracks':
        data = {
          ...(versionTracksData as unknown as VersionTracksProjection),
          currentWorkspace: {
            generator: {
              id: this.state.workbench?.workspace.generator.id ?? 'fabric-1.21.1',
              loader: this.state.workbench?.workspace.generator.loader ?? 'fabric',
              minecraftVersion: this.state.workbench?.workspace.generator.minecraftVersion ?? '1.21.1',
              displayName: this.state.workbench?.workspace.generator.displayName ?? 'Fabric 1.21.1',
              state: this.state.workbench?.workspace.generator.state ?? 'ready'
            },
            status: 'supported',
            reasonCode: 'TRACK_SUPPORTED',
            generatable: true
          }
        } satisfies VersionTracksProjection;
        break;
      case 'list_new_workspace_generators':
        data = {
          schemaVersion: '1.0',
          generators: [
            { generatorId: 'fabric-26.2', loader: 'fabric', minecraftVersion: '26.2', trackId: 'latest_stable', displayName: 'Fabric 26.2', dynamic: true, available: true, workspaceGeneratorName: 'fabric-26.2' },
            { generatorId: 'neoforge-26.2', loader: 'neoforge', minecraftVersion: '26.2', trackId: 'latest_stable', displayName: 'NeoForge 26.2', dynamic: true, available: true, workspaceGeneratorName: 'neoforge-26.2' },
            { generatorId: 'fabric-26.1.2', loader: 'fabric', minecraftVersion: '26.1.2', trackId: 'previous_stable', displayName: 'Fabric 26.1.2', dynamic: true, available: true, workspaceGeneratorName: 'fabric-26.1.2' },
            { generatorId: 'neoforge-26.1.2', loader: 'neoforge', minecraftVersion: '26.1.2', trackId: 'previous_stable', displayName: 'NeoForge 26.1.2', dynamic: true, available: true, workspaceGeneratorName: 'neoforge-26.1.2' },
            { generatorId: 'fabric-1.21.1', loader: 'fabric', minecraftVersion: '1.21.1', trackId: 'minecraft_1_21_1', displayName: 'Fabric 1.21.1', dynamic: false, available: true, workspaceGeneratorName: 'fabric-1.21.1' },
            { generatorId: 'neoforge-1.21.1', loader: 'neoforge', minecraftVersion: '1.21.1', trackId: 'minecraft_1_21_1', displayName: 'NeoForge 1.21.1', dynamic: false, available: true, workspaceGeneratorName: 'neoforge-1.21.1' },
            { generatorId: 'fabric-1.20.1', loader: 'fabric', minecraftVersion: '1.20.1', trackId: 'minecraft_1_20_1', displayName: 'Fabric 1.20.1', dynamic: false, available: true, workspaceGeneratorName: 'fabric-1.20.1' },
            { generatorId: 'neoforge-1.20.1', loader: 'neoforge', minecraftVersion: '1.20.1', trackId: 'minecraft_1_20_1', displayName: 'NeoForge 1.20.1', dynamic: false, available: true, workspaceGeneratorName: 'neoforge-1.20.1' },
            { generatorId: 'resourcepack-1.21.1', loader: 'resource_pack', minecraftVersion: '1.21.1', trackId: 'resource_pack', displayName: 'Resource Pack 1.21.1', dynamic: false, available: true, workspaceGeneratorName: 'resourcepack-1.21.1' },
            { generatorId: 'datapack-26.1.x', loader: 'data_pack', minecraftVersion: '26.1.x', trackId: 'data_pack', displayName: 'Data Pack 26.1.x', dynamic: false, available: true, workspaceGeneratorName: 'datapack-26.1.x' },
            { generatorId: 'datapack-1.21.1', loader: 'data_pack', minecraftVersion: '1.21.1', trackId: 'data_pack', displayName: 'Data Pack 1.21.1', dynamic: false, available: true, workspaceGeneratorName: 'datapack-1.21.1' },
            { generatorId: 'datapack-1.20.1', loader: 'data_pack', minecraftVersion: '1.20.1', trackId: 'data_pack', displayName: 'Data Pack 1.20.1', dynamic: false, available: true, workspaceGeneratorName: 'datapack-1.20.1' }
          ],
          suggestedWorkspaceFoldersRoot: 'C:\\Users\\example\\MCreatorWorkspaces'
        } satisfies NewWorkspaceGeneratorCatalog;
        break;
      case 'get_release_notes':
        data = releaseNotesData;
        break;
      case 'preview_loader_migration': {
        const targetGeneratorId = (query.payload as PreviewLoaderMigrationPayload)?.targetGeneratorId ?? 'neoforge-1.21.1';
        const sourceGeneratorId = this.state.workbench?.workspace.generator.id ?? 'fabric-1.21.1';

        if (targetGeneratorId === 'neoforge-1.21.1') {
          data = {
            kind: 'loader',
            sourceGeneratorId,
            targetGeneratorId,
            sourceHash: 'sha256-mock-hash-4421',
            targetDirectory: null,
            sourceUnchanged: true,
            complete: true,
            items: [
              {
                path: '/generator',
                name: 'generator',
                type: 'generator',
                disposition: 'supported',
                reasonCode: 'GENERATOR_SWITCH',
                nextStep: 'The target copy uses neoforge-1.21.1 as its single active generator.'
              },
              {
                path: '/elements/ruby_ore',
                name: 'ruby_ore',
                type: 'block',
                disposition: 'supported',
                reasonCode: 'COMMON_FIELDS_COPIED',
              nextStep: 'Common Java element fields copy without conversion.'
              },
              {
                path: '/elements/ruby_gem',
                name: 'ruby_gem',
                type: 'item',
                disposition: 'supported',
                reasonCode: 'COMMON_FIELDS_COPIED',
              nextStep: 'Common Java element fields copy without conversion.'
              },
              {
                path: '/elements/ruby_block_recipe',
                name: 'ruby_block_recipe',
                type: 'recipe',
                disposition: 'supported',
                reasonCode: 'COMMON_FIELDS_COPIED',
              nextStep: 'Common Java element fields copy without conversion.'
              },
              {
                path: '/elements/ruby_fire_handler',
                name: 'ruby_fire_handler',
                type: 'procedure',
                disposition: 'substitute',
                reasonCode: 'LOADER_EVENT_SUBSTITUTED',
                nextStep: 'Fabric event listener replaced with equivalent NeoForge subscriber.'
              },
              {
                path: '/elements/ruby_aura_particle',
                name: 'ruby_aura_particle',
                type: 'procedure',
                disposition: 'manual',
                reasonCode: 'LOADER_EXCLUSIVE_FIELDS_PRESERVED',
                nextStep: 'Loader-exclusive fields were copied unchanged and need review in the target generator.'
              }
            ],
            blockedCount: 0,
            lostCount: 0,
            manualCount: 1,
            semanticComparison: null
          } satisfies LoaderMigrationPreview;
        } else if (targetGeneratorId.includes('26.')) {
          data = {
            kind: 'loader',
            sourceGeneratorId,
            targetGeneratorId,
            sourceHash: 'sha256-mock-hash-4421',
            targetDirectory: null,
            sourceUnchanged: true,
            complete: false,
            items: [
              {
                path: '/generator',
                name: 'generator',
                type: 'generator',
                disposition: 'blocked',
                reasonCode: 'TRACK_GENERATE_READY',
                nextStep: 'Choose a first-party Fabric/NeoForge pair on the same Minecraft version.'
              },
              {
                path: '/elements/ruby_ore',
                name: 'ruby_ore',
                type: 'block',
                disposition: 'supported',
                reasonCode: 'COMMON_FIELDS_COPIED',
              nextStep: 'Common Java element fields copy without conversion.'
              },
              {
                path: '/elements/ruby_block_recipe',
                name: 'ruby_block_recipe',
                type: 'recipe',
                disposition: 'substitute',
                reasonCode: 'RECIPE_SCHEMA_UPGRADE',
                nextStep: 'Recipe converted to 26.1 format.'
              },
              {
                path: '/elements/legacy_fluid_registry',
                name: 'legacy_fluid_registry',
                type: 'procedure',
                disposition: 'lost',
                reasonCode: 'API_DEPRECATED_UNAVAILABLE',
                nextStep: '1.21.1 fluid API removed in 26.1; procedure must be rewritten.'
              },
              {
                path: '/elements/render_mixin',
                name: 'render_mixin',
                type: 'procedure',
                disposition: 'blocked',
                reasonCode: 'TRACK_GENERATE_READY',
                nextStep: 'Target generator build evidence is not yet claimed.'
              },
              {
                path: '/elements/ruby_aura_particle',
                name: 'ruby_aura_particle',
                type: 'procedure',
                disposition: 'manual',
                reasonCode: 'RENDER_PIPELINE_CHANGED',
                nextStep: 'Particle registration requires manual review in 26.1.'
              }
            ],
            blockedCount: 2,
            lostCount: 1,
            manualCount: 1,
            semanticComparison: null
          } satisfies LoaderMigrationPreview;
        } else {
          data = {
            kind: 'loader',
            sourceGeneratorId,
            targetGeneratorId,
            sourceHash: 'sha256-mock-hash-4421',
            targetDirectory: null,
            sourceUnchanged: true,
            complete: false,
            items: [
              {
                path: '/generator',
                name: 'generator',
                type: 'generator',
                disposition: 'blocked',
                reasonCode: 'VERSION_TRACK_GENERATOR_MISSING',
                nextStep: 'Choose a first-party Fabric/NeoForge pair on the same Minecraft version.'
              }
            ],
            blockedCount: 1,
            lostCount: 0,
            manualCount: 0,
            semanticComparison: null
          } satisfies LoaderMigrationPreview;
        }
        break;
      }
      case 'preview_upstream_import': {
        const _sourceWorkspacePath = (query.payload as PreviewUpstreamImportPayload)?.sourceWorkspacePath ?? 'fixtures/upstream/sample_workspace';
        void _sourceWorkspacePath;
        data = {
          kind: 'upstream_import',
          sourceGeneratorId: 'mcreator-2024.2-fabric',
          targetGeneratorId: 'fabric-1.21.1',
          sourceHash: 'sha256-upstream-hash-7711',
          targetDirectory: null,
          sourceUnchanged: true,
          complete: true,
          items: [
            {
              path: '/workspace.mcreator',
              name: 'workspace',
              type: 'workspace',
              disposition: 'supported',
              reasonCode: 'UPSTREAM_WORKSPACE_COPIED',
              nextStep: 'The upstream workspace is copied; the source directory is left untouched.'
            },
            {
              path: '/workspaceSettings/currentGenerator',
              name: 'generator',
              type: 'generator',
              disposition: 'supported',
              reasonCode: 'GENERATOR_PRESERVED',
              nextStep: 'The original generator identifier is preserved in the copy.'
            },
            {
              path: '/elements/copper_sword',
              name: 'copper_sword',
              type: 'item',
              disposition: 'supported',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            },
            {
              path: '/elements/copper_block',
              name: 'copper_block',
              type: 'block',
              disposition: 'supported',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            },
            {
              path: '/elements/copper_pickaxe_recipe',
              name: 'copper_pickaxe_recipe',
              type: 'recipe',
              disposition: 'supported',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            },
            {
              path: '/elements/copper_strike_proc',
              name: 'copper_strike_proc',
              type: 'procedure',
              disposition: 'substitute',
              reasonCode: 'ELEMENT_COPIED',
              nextStep: 'Known Java element copied with its original definition.'
            }
          ],
          blockedCount: 0,
          lostCount: 0,
          manualCount: 0,
          semanticComparison: null
        } satisfies UpstreamImportPreview;
        break;
      }
      case 'list_publish_batches':
        data = { items: this.state.publishBatches } satisfies PublishBatchListProjection;
        break;
      case 'get_element_coverage':
        data = (releaseNotesData as { elementCoverage: ElementCoverage }).elementCoverage;
        break;
      case 'get_upstream_tools':
        data = (releaseNotesData as { upstreamTools: UpstreamToolCatalogProjection }).upstreamTools;
        break;
      case 'list_installed_plugins':
        data = {
          loadsJava: false,
          scannedRoots: ['plugins'],
          plugins: [
            {
              pluginId: 'generator-1.21.1',
              path: 'plugins/generator-1.21.1',
              firstParty: true,
              level: 'A',
              route: 'RESOURCE_PIPELINE',
              containsJavaCode: false,
              versionSupported: true,
              displayName: 'Generator 1.21.1',
              version: '1.0'
            }
          ]
        } satisfies InstalledPluginInventory;
        break;
      case 'get_element_visual_preview': {
        data = { schemaVersion: '1.0', elementId: (query.payload as { elementId: string }).elementId,
          scene: { kind: 'unavailable', reason: 'model_geometry_missing' } };
        break;
      }
      case 'get_mod_element_editor': {
        const elemId = (query.payload as { elementId?: UUID })?.elementId;
        if (elemId && this.state.elementEditors[elemId]) {
          data = this.state.elementEditors[elemId];
        } else {
          // Generate and cache a default editor projection. The shape mirrors
          // the EditorField contract (control kinds, constraints, readOnly
          // loader extensions) so the UI renders purely schema-driven.
          const elem = this.state.elements.find((e) => e.id === elemId) || this.state.elements[0];
          let editor: ModElementEditorProjection;

          if (elem?.type === 'function') {
            editor = {
              element: elem,
              sections: [
                {
                  id: 'function.general',
                  title: { key: 'editor.general', fallback: 'Function Attributes' },
                  fields: [
                    {
                      path: '/name',
                      label: { key: 'field.name', fallback: 'Identifier Name' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem.name,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/displayName',
                      label: { key: 'field.displayName', fallback: 'Display Name' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem.displayName,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/namespace',
                      label: { key: 'field.namespace', fallback: 'Namespace' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: 'copperbench',
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/code',
                      label: { key: 'field.code', fallback: 'Commands' },
                      control: 'textarea',
                      required: false,
                      readOnly: false,
                      value: '# 函数: 初始化事件\ntellraw @a {"text":"[Copperbench] 函数已触发","color":"aqua"}\nparticle minecraft:totem_of_undying ~ ~1 ~ 0.5 0.5 0.5 0.2 30\n',
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/tags',
                      label: { key: 'field.tags', fallback: 'Tags' },
                      control: 'text',
                      required: false,
                      readOnly: false,
                      value: ['minecraft:load'],
                      options: [],
                      diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'loottable') {
            editor = {
              element: elem,
              sections: [
                {
                  id: 'loottable.general',
                  title: { key: 'editor.general', fallback: 'Loot Table Attributes' },
                  fields: [
                    {
                      path: '/name',
                      label: { key: 'field.name', fallback: 'Identifier Name' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem.name,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/displayName',
                      label: { key: 'field.displayName', fallback: 'Display Name' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem.displayName,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/type',
                      label: { key: 'field.type', fallback: 'Type' },
                      control: 'select',
                      required: true,
                      readOnly: false,
                      value: 'Block',
                      options: [
                        { value: 'Block', label: { key: 'field.option', fallback: 'Block' }, disabled: false },
                        { value: 'Entity', label: { key: 'field.option', fallback: 'Entity' }, disabled: false },
                        { value: 'Chest', label: { key: 'field.option', fallback: 'Chest' }, disabled: false },
                        { value: 'Generic', label: { key: 'field.option', fallback: 'Generic' }, disabled: false }
                      ],
                      diagnostics: []
                    },
                    {
                      path: '/pools',
                      label: { key: 'field.pools', fallback: 'Pools' },
                      control: 'json',
                      required: false,
                      readOnly: false,
                      value: [
                        {
                          id: 'pool_1',
                          name: '主掉落池',
                          minrolls: 1,
                          minRolls: 1,
                          maxrolls: 1,
                          maxRolls: 1,
                          hasbonusrolls: false,
                          hasBonusRolls: false,
                          minbonusrolls: 0,
                          minBonusRolls: 0,
                          maxbonusrolls: 0,
                          maxBonusRolls: 0,
                          conditions: [{ type: 'minecraft:survives_explosion' }],
                          entries: [
                            {
                              id: 'entry_1',
                              type: 'item',
                              item: 'minecraft:copper_ingot',
                              weight: 1,
                              minCount: 1,
                              maxCount: 2,
                              minEnchantmentLevel: 0,
                              maxEnchantmentLevel: 0,
                              affectedByFortune: true,
                              explosionDecay: true,
                              silkTouchMode: 0
                            }
                          ]
                        }
                      ],
                      options: [],
                      diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'achievement') {
            editor = {
              element: elem,
              sections: [
                {
                  id: 'achievement.general',
                  title: { key: 'editor.general', fallback: 'Advancement Settings' },
                  fields: [
                    {
                      path: '/name',
                      label: { key: 'field.name', fallback: 'Identifier Name' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem.name,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/displayName',
                      label: { key: 'field.displayName', fallback: 'Display Name' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem.displayName,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/title',
                      label: { key: 'field.title', fallback: 'Title' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem.displayName,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/description',
                      label: { key: 'field.description', fallback: 'Description' },
                      control: 'textarea',
                      required: false,
                      readOnly: false,
                      value: '探索未知领域并制作你的第一个铜制工具。',
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/icon',
                      label: { key: 'field.icon', fallback: 'Icon' },
                      control: 'resource_reference',
                      required: true,
                      readOnly: false,
                      value: 'minecraft:diamond',
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/frame',
                      label: { key: 'field.frame', fallback: 'Frame' },
                      control: 'select',
                      required: true,
                      readOnly: false,
                      value: 'task',
                      options: [
                        { value: 'task', label: { key: 'field.option', fallback: 'Task' }, disabled: false },
                        { value: 'goal', label: { key: 'field.option', fallback: 'Goal' }, disabled: false },
                        { value: 'challenge', label: { key: 'field.option', fallback: 'Challenge' }, disabled: false }
                      ],
                      diagnostics: []
                    },
                    {
                      path: '/parent',
                      label: { key: 'field.parent', fallback: 'Parent' },
                      control: 'procedure_reference',
                      required: false,
                      readOnly: false,
                      value: 'root',
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/showPopup',
                      label: { key: 'field.showPopup', fallback: 'Show Popup' },
                      control: 'toggle',
                      required: false,
                      readOnly: false,
                      value: true,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/announceToChat',
                      label: { key: 'field.announceToChat', fallback: 'Announce Chat' },
                      control: 'toggle',
                      required: false,
                      readOnly: false,
                      value: true,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/hideIfNotCompleted',
                      label: { key: 'field.hideIfNotCompleted', fallback: 'Hide' },
                      control: 'toggle',
                      required: false,
                      readOnly: false,
                      value: false,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/disableDisplay',
                      label: { key: 'field.disableDisplay', fallback: 'Disable Display' },
                      control: 'toggle',
                      required: false,
                      readOnly: false,
                      value: false,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/rewardXP',
                      label: { key: 'field.rewardXP', fallback: 'Reward XP' },
                      control: 'number',
                      required: false,
                      readOnly: false,
                      value: 50,
                      options: [],
                      constraints: { min: 0, max: 64000, step: 10 },
                      diagnostics: []
                    },
                    {
                      path: '/rewardLoot',
                      label: { key: 'field.rewardLoot', fallback: 'Reward Loot' },
                      control: 'json',
                      required: false,
                      readOnly: false,
                      value: [],
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/rewardRecipes',
                      label: { key: 'field.rewardRecipes', fallback: 'Reward Recipes' },
                      control: 'json',
                      required: false,
                      readOnly: false,
                      value: [],
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/rewardFunction',
                      label: { key: 'field.rewardFunction', fallback: 'Reward Function' },
                      control: 'procedure_reference',
                      required: false,
                      readOnly: false,
                      value: '',
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/triggerxml',
                      label: { key: 'field.triggerxml', fallback: 'Trigger XML' },
                      control: 'textarea',
                      required: false,
                      readOnly: false,
                      value: '<xml xmlns="https://developers.google.com/blockly/xml"><block type="advancement_trigger"><next><shadow type="custom_trigger"></shadow></next></block></xml>',
                      options: [],
                      diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'livingentity') {
            const procedureOptions = this.state.elements
              .filter((candidate) => candidate.type === 'procedure' || candidate.type === 'function')
              .map((candidate) => ({
                value: candidate.name,
                label: { key: 'field.option', fallback: `${candidate.displayName} · ${candidate.type}` },
                disabled: false
              }));
            editor = {
              element: elem,
              sections: [
                {
                  id: 'identity',
                  title: { key: 'editor.section.identity', fallback: 'Identity' },
                  fields: [
                    {
                      path: '/mobName', label: { key: 'field.mobName', fallback: 'Mob Name' }, control: 'text',
                      required: true, readOnly: false, value: elem.name, options: [], diagnostics: []
                    },
                    {
                      path: '/mobLabel', label: { key: 'field.mobLabel', fallback: 'Mob Label' }, control: 'text',
                      required: true, readOnly: false, value: elem.displayName, options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'appearance',
                  title: { key: 'editor.section.appearance', fallback: 'Appearance' },
                  fields: [
                    {
                      path: '/mobModelName', label: { key: 'field.mobModelName', fallback: 'Model' }, control: 'text',
                      required: true, readOnly: false, value: 'Biped', options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'resources',
                  title: { key: 'editor.section.resources', fallback: 'Resources' },
                  fields: [
                    {
                      path: '/mobModelTexture', label: { key: 'field.mobModelTexture', fallback: 'Model Texture' },
                      control: 'resource_reference', required: true, readOnly: false,
                      value: 'textures/entity/copper_guardian.png', options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'attributes',
                  title: { key: 'editor.section.attributes', fallback: 'Attributes' },
                  fields: [
                    {
                      path: '/health', label: { key: 'field.health', fallback: 'Health' }, control: 'number',
                      required: false, readOnly: false, value: 20, options: [],
                      constraints: { min: 0, max: 1024, step: 1 }, diagnostics: []
                    },
                    {
                      path: '/movementSpeed', label: { key: 'field.movementSpeed', fallback: 'Movement Speed' },
                      control: 'number', required: false, readOnly: false, value: 0.3, options: [],
                      constraints: { min: 0, max: 50, step: 0.1 }, diagnostics: []
                    }
                  ]
                },
                {
                  id: 'behavior',
                  title: { key: 'editor.section.behavior', fallback: 'Behavior' },
                  fields: [
                    {
                      path: '/hasAI', label: { key: 'field.hasAI', fallback: 'Has AI' }, control: 'toggle',
                      required: false, readOnly: false, value: true, options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'spawning',
                  title: { key: 'editor.section.spawning', fallback: 'Spawning' },
                  fields: [
                    {
                      path: '/spawnThisMob', label: { key: 'field.spawnThisMob', fallback: 'Spawn This Mob' },
                      control: 'toggle', required: false, readOnly: false, value: true, options: [], diagnostics: []
                    },
                    {
                      path: '/spawningProbability', label: { key: 'field.spawningProbability', fallback: 'Spawn Weight' },
                      control: 'number', required: false, readOnly: false, value: 20, options: [],
                      constraints: { min: 1, max: 1000, step: 1 }, diagnostics: []
                    }
                  ]
                },
                {
                  id: 'events',
                  title: { key: 'editor.section.events', fallback: 'Events' },
                  fields: [
                    {
                      path: '/whenMobDies', label: { key: 'field.whenMobDies', fallback: 'When Mob Dies' },
                      control: 'procedure_reference', required: false, readOnly: false, value: '',
                      options: procedureOptions, diagnostics: []
                    }
                  ]
                },
                {
                  id: 'advanced',
                  title: { key: 'editor.section.advanced', fallback: 'Advanced' },
                  fields: [
                    {
                      path: '/hasSpawnEgg', label: { key: 'field.hasSpawnEgg', fallback: 'Has Spawn Egg' },
                      control: 'toggle', required: false, readOnly: false, value: true, options: [], diagnostics: []
                    },
                    {
                      path: '/isBoss', label: { key: 'field.isBoss', fallback: 'Boss' }, control: 'toggle',
                      required: false, readOnly: false, value: false, options: [], diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'biome') {
            const blockOptions = ['Blocks.GRASS', 'Blocks.DIRT#0', 'Blocks.STONE#0'].map((value) => ({
              value,
              label: { key: 'field.option', fallback: value },
              disabled: false
            }));
            editor = {
              element: elem,
              sections: [
                {
                  id: 'climate',
                  title: { key: 'editor.section.climate', fallback: 'Climate' },
                  fields: [
                    {
                      path: '/temperature', label: { key: 'field.temperature', fallback: 'Temperature' },
                      control: 'number', required: false, readOnly: false, value: 0.5, options: [],
                      constraints: { min: -1, max: 2, step: 0.1 }, diagnostics: []
                    }
                  ]
                },
                {
                  id: 'appearance',
                  title: { key: 'editor.section.appearance', fallback: 'Appearance' },
                  fields: [
                    {
                      path: '/spawnParticles', label: { key: 'field.spawnParticles', fallback: 'Spawn Particles' },
                      control: 'toggle', required: false, readOnly: false, value: false, options: [], diagnostics: []
                    },
                    {
                      path: '/particleToSpawn', label: { key: 'field.particleToSpawn', fallback: 'Particle' },
                      control: 'text', required: false, readOnly: false, value: null, options: [],
                      condition: { operator: 'any_truthy', paths: ['/spawnParticles'] }, diagnostics: []
                    }
                  ]
                },
                {
                  id: 'generation',
                  title: { key: 'editor.section.generation', fallback: 'Generation' },
                  fields: [
                    {
                      path: '/groundBlock', label: { key: 'field.groundBlock', fallback: 'Ground Block' },
                      control: 'element_reference', required: true, readOnly: false, value: 'Blocks.GRASS',
                      options: blockOptions, diagnostics: []
                    },
                    {
                      path: '/undergroundBlock', label: { key: 'field.undergroundBlock', fallback: 'Underground Block' },
                      control: 'element_reference', required: true, readOnly: false, value: 'Blocks.DIRT#0',
                      options: blockOptions, diagnostics: []
                    },
                    {
                      path: '/treeType', label: { key: 'field.treeType', fallback: 'Tree Type' }, control: 'select',
                      required: false, readOnly: false, value: 0,
                      options: [
                        { value: 0, label: { key: 'field.option', fallback: 'Vanilla trees' }, disabled: false },
                        { value: 1, label: { key: 'field.option', fallback: 'Custom trees' }, disabled: false }
                      ], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'spawning',
                  title: { key: 'editor.section.spawning', fallback: 'Spawning' },
                  fields: [
                    {
                      path: '/spawnInCaves', label: { key: 'field.spawnInCaves', fallback: 'Spawn In Caves' },
                      control: 'toggle', required: false, readOnly: false, value: false, options: [], diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'dimension') {
            const biomeOptions = [
              '#is_overworld', '#is_nether', '#is_end',
              ...this.state.elements
                .filter((candidate) => candidate.type === 'biome')
                .map((candidate) => `CUSTOM:${candidate.name}`)
            ].map((value) => ({
              value,
              label: { key: 'field.option', fallback: value },
              disabled: false
            }));
            editor = {
              element: elem,
              sections: [
                {
                  id: 'generation',
                  title: { key: 'editor.section.generation', fallback: 'Generation' },
                  fields: [
                    {
                      path: '/biomesInDimension', label: { key: 'field.name', fallback: 'Biomes in Dimension' },
                      control: 'element_reference_list', required: true, readOnly: false, value: [],
                      options: biomeOptions, diagnostics: []
                    },
                    {
                      path: '/worldGenType', label: { key: 'field.name', fallback: 'World Generation Type' },
                      control: 'select', required: true, readOnly: false, value: 'Normal world gen',
                      options: ['Normal world gen', 'Nether like gen', 'End like gen'].map((value) => ({
                        value, label: { key: 'field.option', fallback: value }, disabled: false
                      })), diagnostics: []
                    },
                    {
                      path: '/mainFillerBlock', label: { key: 'field.name', fallback: 'Main Filler Block' },
                      control: 'element_reference', required: true, readOnly: false, value: 'Blocks.STONE#0',
                      options: [
                        { value: 'Blocks.STONE#0', label: { key: 'field.option', fallback: 'Blocks.STONE#0' }, disabled: false },
                        { value: 'Blocks.OBSIDIAN', label: { key: 'field.option', fallback: 'Blocks.OBSIDIAN' }, disabled: false }
                      ], diagnostics: []
                    },
                    {
                      path: '/fluidBlock', label: { key: 'field.name', fallback: 'Fluid Block' },
                      control: 'element_reference', required: true, readOnly: false, value: 'Blocks.WATER',
                      options: [
                        { value: 'Blocks.WATER', label: { key: 'field.option', fallback: 'Blocks.WATER' }, disabled: false },
                        { value: 'Blocks.LAVA', label: { key: 'field.option', fallback: 'Blocks.LAVA' }, disabled: false }
                      ], diagnostics: []
                    },
                    {
                      path: '/seaLevel', label: { key: 'field.name', fallback: 'Sea Level' },
                      control: 'number', required: false, readOnly: false, value: 63, options: [],
                      constraints: { min: -1024, max: 1024, step: 1 }, diagnostics: []
                    },
                    {
                      path: '/enablePortal', label: { key: 'field.name', fallback: 'Enable Portal' },
                      control: 'toggle', required: false, readOnly: false, value: false, options: [], diagnostics: []
                    },
                    {
                      path: '/portalFrame', label: { key: 'field.name', fallback: 'Portal Frame' },
                      control: 'element_reference', required: false, readOnly: false, value: null,
                      options: [
                        { value: 'Blocks.OBSIDIAN', label: { key: 'field.option', fallback: 'Blocks.OBSIDIAN' }, disabled: false },
                        { value: 'Blocks.STONE#0', label: { key: 'field.option', fallback: 'Blocks.STONE#0' }, disabled: false }
                      ],
                      condition: { operator: 'any_truthy', paths: ['/enablePortal'] }, diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'plant') {
            editor = {
              element: elem,
              sections: [
                {
                  id: 'behavior',
                  title: { key: 'editor.section.behavior', fallback: 'Behavior' },
                  fields: [
                    {
                      path: '/plantType', label: { key: 'field.name', fallback: 'Plant Type' },
                      control: 'select', required: false, readOnly: false, value: 'normal',
                      options: [
                        { value: 'normal', label: { key: 'field.option', fallback: 'normal' }, disabled: false },
                        { value: 'double', label: { key: 'field.option', fallback: 'double' }, disabled: false }
                      ], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'resources',
                  title: { key: 'editor.section.resources', fallback: 'Resources' },
                  fields: [
                    {
                      path: '/textureBottom', label: { key: 'field.name', fallback: 'Bottom Texture' },
                      control: 'resource_reference', required: false, readOnly: false, value: '', options: [],
                      resourceType: 'block',
                      condition: { operator: 'any_truthy', paths: ['/plantType'], expressions: ['plantType %= double'] },
                      diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'projectile') {
            const procedureOptions = this.state.elements
              .filter((candidate) => candidate.type === 'procedure' || candidate.type === 'function')
              .map((candidate) => ({
                value: candidate.name,
                label: { key: 'field.option', fallback: `${candidate.displayName} · ${candidate.type}` },
                disabled: false
              }));
            const itemOptions = this.state.elements
              .filter((candidate) => ['block', 'item', 'armor', 'tool', 'plant', 'fluid', 'specialentity'].includes(String(candidate.type)))
              .map((candidate) => ({
                value: `CUSTOM:${candidate.name}`,
                label: { key: 'field.option', fallback: `${candidate.displayName} · ${candidate.type}` },
                disabled: false
              }));
            editor = {
              element: elem,
              sections: [
                {
                  id: 'equipment',
                  title: { key: 'editor.section.equipment', fallback: 'Equipment' },
                  fields: [
                    {
                      path: '/projectileItem', label: { key: 'field.projectileItem', fallback: 'Projectile Item' },
                      control: 'element_reference', required: false, readOnly: false, value: '', options: itemOptions,
                      referenceTypes: ['block', 'item', 'armor', 'tool', 'plant', 'fluid', 'specialentity'], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'resources',
                  title: { key: 'editor.section.resources', fallback: 'Resources' },
                  fields: [
                    {
                      path: '/customModelTexture', label: { key: 'field.customModelTexture', fallback: 'Model Texture' },
                      control: 'resource_reference', required: false, readOnly: false, value: '', options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'attributes',
                  title: { key: 'editor.section.attributes', fallback: 'Attributes' },
                  fields: [
                    {
                      path: '/power', label: { key: 'field.power', fallback: 'Power' }, control: 'number',
                      required: false, readOnly: false, value: 1, options: [],
                      constraints: { min: 0, max: 100, step: 0.1 }, diagnostics: []
                    },
                    {
                      path: '/damage', label: { key: 'field.damage', fallback: 'Damage' }, control: 'number',
                      required: false, readOnly: false, value: 2, options: [],
                      constraints: { min: 0, max: 100, step: 0.1 }, diagnostics: []
                    }
                  ]
                },
                {
                  id: 'events',
                  title: { key: 'editor.section.events', fallback: 'Events' },
                  fields: [
                    {
                      path: '/onHitsBlock', label: { key: 'field.onHitsBlock', fallback: 'On Hits Block' },
                      control: 'procedure_reference', required: false, readOnly: false, value: '',
                      options: procedureOptions, diagnostics: []
                    },
                    {
                      path: '/onFlyingTick', label: { key: 'field.onFlyingTick', fallback: 'On Flying Tick' },
                      control: 'procedure_reference', required: false, readOnly: false, value: '',
                      options: procedureOptions, diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'villagertrade') {
            const itemReferenceTypes = ['block', 'item', 'armor', 'tool', 'plant', 'fluid', 'specialentity'] as const;
            const itemOptions = this.state.elements
              .filter((candidate) => itemReferenceTypes.includes(candidate.type as typeof itemReferenceTypes[number]))
              .map((candidate) => ({
                value: `CUSTOM:${candidate.name}`,
                label: { key: 'field.option', fallback: `${candidate.displayName} · ${candidate.type}` },
                disabled: false
              }));
            const professionOptions = this.state.elements
              .filter((candidate) => candidate.type === 'villagerprofession')
              .map((candidate) => ({
                value: `CUSTOM:${candidate.name}`,
                label: { key: 'field.option', fallback: `${candidate.displayName} · villagerprofession` },
                disabled: false
              }));
            const tradeItemFields = [
              { path: '/price1', label: { key: 'field.price1', fallback: 'Price 1' }, control: 'element_reference' as const, required: false, readOnly: false, value: '', options: itemOptions, referenceTypes: [...itemReferenceTypes], diagnostics: [] },
              { path: '/countPrice1', label: { key: 'field.countPrice1', fallback: 'Price 1 Count' }, control: 'number' as const, required: false, readOnly: false, value: 1, options: [], constraints: { min: 1, max: 64, step: 1 }, diagnostics: [] },
              { path: '/price2', label: { key: 'field.price2', fallback: 'Price 2' }, control: 'element_reference' as const, required: false, readOnly: false, value: '', options: itemOptions, referenceTypes: [...itemReferenceTypes], diagnostics: [] },
              { path: '/countPrice2', label: { key: 'field.countPrice2', fallback: 'Price 2 Count' }, control: 'number' as const, required: false, readOnly: false, value: 1, options: [], constraints: { min: 0, max: 64, step: 1 }, diagnostics: [] },
              { path: '/offer', label: { key: 'field.offer', fallback: 'Offer' }, control: 'element_reference' as const, required: false, readOnly: false, value: '', options: itemOptions, referenceTypes: [...itemReferenceTypes], diagnostics: [] },
              { path: '/countOffer', label: { key: 'field.countOffer', fallback: 'Offer Count' }, control: 'number' as const, required: false, readOnly: false, value: 1, options: [], constraints: { min: 1, max: 64, step: 1 }, diagnostics: [] },
              { path: '/level', label: { key: 'field.level', fallback: 'Level' }, control: 'number' as const, required: false, readOnly: false, value: 1, options: [], constraints: { min: 1, max: 5, step: 1 }, diagnostics: [] },
              { path: '/maxTrades', label: { key: 'field.maxTrades', fallback: 'Max Trades' }, control: 'number' as const, required: false, readOnly: false, value: 12, options: [], constraints: { min: 1, max: 64, step: 1 }, diagnostics: [] },
              { path: '/xp', label: { key: 'field.xp', fallback: 'XP' }, control: 'number' as const, required: false, readOnly: false, value: 1, options: [], constraints: { min: 0, max: 1000, step: 1 }, diagnostics: [] },
              { path: '/priceMultiplier', label: { key: 'field.priceMultiplier', fallback: 'Price Multiplier' }, control: 'number' as const, required: false, readOnly: false, value: 0.05, options: [], constraints: { min: 0, max: 1, step: 0.05 }, diagnostics: [] }
            ];
            editor = {
              element: elem,
              sections: [
                {
                  id: 'equipment',
                  title: { key: 'editor.section.equipment', fallback: 'Trade' },
                  fields: [
                    {
                      path: '/villagerProfession', label: { key: 'field.villagerProfession', fallback: 'Villager Profession' },
                      control: 'element_reference', required: false, readOnly: false, value: '', options: professionOptions,
                      referenceTypes: ['villagerprofession'], diagnostics: []
                    },
                    {
                      path: '/trades', label: { key: 'field.trades', fallback: 'Trades' }, control: 'structured_list',
                      required: false, readOnly: false, value: [], options: [], itemFields: tradeItemFields,
                      itemTemplate: {
                        price1: '', countPrice1: 1, price2: '', countPrice2: 1, offer: '', countOffer: 1,
                        level: 1, maxTrades: 12, xp: 1, priceMultiplier: 0.05
                      }, diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'overlay') {
            editor = {
              element: elem,
              sections: [
                {
                  id: 'layout',
                  title: { key: 'editor.section.layout', fallback: 'Layout' },
                  fields: [
                    { path: '/gridSettings/spacingX', label: { key: 'field.name', fallback: 'Grid X' }, control: 'number', required: false, readOnly: false, value: 9, options: [], diagnostics: [] },
                    { path: '/gridSettings/spacingY', label: { key: 'field.name', fallback: 'Grid Y' }, control: 'number', required: false, readOnly: false, value: 9, options: [], diagnostics: [] },
                    { path: '/gridSettings/offsetX', label: { key: 'field.name', fallback: 'Offset X' }, control: 'number', required: false, readOnly: false, value: 0, options: [], diagnostics: [] },
                    { path: '/gridSettings/offsetY', label: { key: 'field.name', fallback: 'Offset Y' }, control: 'number', required: false, readOnly: false, value: 0, options: [], diagnostics: [] },
                    { path: '/gridSettings/snapOnGrid', label: { key: 'field.name', fallback: 'Snap on Grid' }, control: 'toggle', required: false, readOnly: false, value: false, options: [], diagnostics: [] }
                  ]
                },
                {
                  id: 'components',
                  title: { key: 'editor.section.components', fallback: 'Components' },
                  fields: [
                    { path: '/components', label: { key: 'field.name', fallback: 'Components' }, control: 'json', required: false, readOnly: false, value: [], options: [], diagnostics: [] }
                  ]
                },
                {
                  id: 'behavior',
                  title: { key: 'editor.section.behavior', fallback: 'Behavior' },
                  fields: [
                    { path: '/priority', label: { key: 'field.name', fallback: 'Priority' }, control: 'select', required: false, readOnly: false, value: 'NORMAL', options: ['LOWEST', 'LOW', 'NORMAL', 'HIGH', 'HIGHEST'].map((value) => ({ value, label: { key: 'field.option', fallback: value }, disabled: false })), diagnostics: [] },
                    { path: '/overlayTarget', label: { key: 'field.name', fallback: 'Overlay Target' }, control: 'text', required: true, readOnly: false, value: 'Ingame', options: [], diagnostics: [] },
                    { path: '/displayCondition', label: { key: 'field.name', fallback: 'Display Condition' }, control: 'procedure_reference', required: false, readOnly: false, value: null, options: [], diagnostics: [] }
                  ]
                },
                {
                  id: 'resources',
                  title: { key: 'editor.section.resources', fallback: 'Resources' },
                  fields: [
                    { path: '/baseTexture', label: { key: 'field.name', fallback: 'Base Texture' }, control: 'resource_reference', required: false, readOnly: false, value: '', options: [], diagnostics: [] }
                  ]
                }
              ],
              capabilities: []
            };
          } else if (elem?.type === 'gui') {
            editor = {
              element: elem,
              sections: [
                {
                  id: 'identity',
                  title: { key: 'editor.section.identity', fallback: 'Identity' },
                  fields: [
                    {
                      path: '/displayName',
                      label: { key: 'field.displayName', fallback: 'Display Name' },
                      control: 'text', required: true, readOnly: false, value: elem.displayName,
                      options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'layout',
                  title: { key: 'editor.section.layout', fallback: 'Layout' },
                  fields: [
                    {
                      path: '/type', label: { key: 'field.name', fallback: 'GUI Type' }, control: 'select',
                      required: true, readOnly: false, value: 0,
                      options: [
                        { value: 0, label: { key: 'field.option', fallback: 'Without slots' }, disabled: false },
                        { value: 1, label: { key: 'field.option', fallback: 'With slots' }, disabled: false }
                      ], diagnostics: []
                    },
                    {
                      path: '/width', label: { key: 'field.name', fallback: 'Width' }, control: 'number',
                      required: true, readOnly: false, value: 176, options: [], constraints: { min: 0, max: 512, step: 1 }, diagnostics: []
                    },
                    {
                      path: '/height', label: { key: 'field.name', fallback: 'Height' }, control: 'number',
                      required: true, readOnly: false, value: 166, options: [], constraints: { min: 0, max: 512, step: 1 }, diagnostics: []
                    },
                    {
                      path: '/inventoryOffsetX', label: { key: 'field.name', fallback: 'Inventory Offset X' }, control: 'number',
                      required: false, readOnly: false, value: 0, options: [], diagnostics: []
                    },
                    {
                      path: '/inventoryOffsetY', label: { key: 'field.name', fallback: 'Inventory Offset Y' }, control: 'number',
                      required: false, readOnly: false, value: 0, options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'components',
                  title: { key: 'editor.section.components', fallback: 'Components' },
                  fields: [
                    {
                      path: '/components', label: { key: 'field.name', fallback: 'Components' }, control: 'json',
                      required: false, readOnly: false,
                      value: [
                        {
                          type: 'button',
                          data: {
                            anchorPoint: null, x: 174, y: 110, locked: false,
                            width: 80, height: 20, name: 'button_1', text: 'Button',
                            isUndecorated: false, onClick: null, displayCondition: null
                          }
                        }
                      ],
                      options: [], diagnostics: []
                    }
                  ]
                },
                {
                  id: 'behavior',
                  title: { key: 'editor.section.behavior', fallback: 'Behavior' },
                  fields: [
                    {
                      path: '/renderBgLayer', label: { key: 'field.name', fallback: 'Render Background' }, control: 'toggle',
                      required: false, readOnly: false, value: true, options: [], diagnostics: []
                    },
                    {
                      path: '/doesPauseGame', label: { key: 'field.name', fallback: 'Pause Game' }, control: 'toggle',
                      required: false, readOnly: false, value: false, options: [], diagnostics: []
                    },
                    {
                      path: '/onOpen', label: { key: 'field.name', fallback: 'On Open' }, control: 'procedure_reference',
                      required: false, readOnly: false, value: null, options: [], diagnostics: []
                    },
                    {
                      path: '/onTick', label: { key: 'field.name', fallback: 'On Tick' }, control: 'procedure_reference',
                      required: false, readOnly: false, value: null, options: [], diagnostics: []
                    },
                    {
                      path: '/onClosed', label: { key: 'field.name', fallback: 'On Closed' }, control: 'procedure_reference',
                      required: false, readOnly: false, value: null, options: [], diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: []
            };
          } else {
            editor = {
              element: elem,
              sections: [
                {
                  id: 'block.general',
                  title: { key: 'editor.general', fallback: 'General Attributes (通用属性)' },
                  fields: [
                    {
                      path: '/fields/name',
                      label: { key: 'field.name', fallback: 'Identifier Name (内部标识符)' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem?.name ?? 'custom_block',
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/fields/displayName',
                      label: { key: 'field.displayName', fallback: 'Display Name (显示名称)' },
                      control: 'text',
                      required: true,
                      readOnly: false,
                      value: elem?.displayName ?? 'Custom Block',
                      options: [],
                      diagnostics: []
                    }
                  ]
                },
                {
                  id: 'block.behavior',
                  title: { key: 'editor.behavior', fallback: 'Physical & Mining (物理挖掘特性)' },
                  fields: [
                    {
                      path: '/fields/hardness',
                      label: { key: 'field.hardness', fallback: 'Hardness (硬度)' },
                      control: 'number',
                      required: true,
                      readOnly: false,
                      value: 2.0,
                      options: [],
                      constraints: { min: 0, max: 100, step: 0.5 },
                      diagnostics: []
                    },
                    {
                      path: '/fields/material',
                      label: { key: 'field.material', fallback: 'Material (材质)' },
                      control: 'select',
                      required: true,
                      readOnly: false,
                      value: 'stone',
                      options: [
                        { value: 'wood', label: { key: 'material.wood', fallback: 'Wood (木材)' }, disabled: false },
                        { value: 'stone', label: { key: 'material.stone', fallback: 'Stone (石材)' }, disabled: false },
                        { value: 'metal', label: { key: 'material.metal', fallback: 'Metal (金属)' }, disabled: false }
                      ],
                      diagnostics: []
                    },
                    {
                      path: '/fields/flammable',
                      label: { key: 'field.flammable', fallback: 'Flammable (可燃)' },
                      control: 'toggle',
                      required: false,
                      readOnly: false,
                      value: false,
                      options: [],
                      diagnostics: []
                    },
                    {
                      path: '/loaderExtensions/neoforge/fireSpreadSpeed',
                      label: { key: 'field.fireSpreadSpeed', fallback: 'Fire Spread Speed (火焰蔓延速度)' },
                      help: {
                        key: 'field.loader_specific_preserved',
                        fallback: 'This NeoForge field is preserved but unavailable while Fabric is active.'
                      },
                      control: 'number',
                      required: false,
                      readOnly: true,
                      value: 5,
                      options: [],
                      constraints: { min: 0, max: 100, step: 1 },
                      diagnostics: []
                    }
                  ]
                }
              ],
              capabilities: [
                {
                  id: 'block.fire_spread_speed',
                  availability: 'unavailable',
                  reasonCode: 'ACTIVE_LOADER_UNSUPPORTED_FIELD',
                  message: {
                    key: 'capability.active_loader_unsupported_field',
                    fallback: 'This NeoForge field is preserved but not editable while Fabric is active.',
                    args: { loader: 'fabric' }
                  },
                  affectedPaths: ['/loaderExtensions/neoforge/fireSpreadSpeed']
                }
              ]
            };
          };
          if (elem) {
            this.state.elementEditors[elem.id] = editor;
          }
          data = editor;
        }
        break;
      }
      case 'preview_mod_element_change': {
        const payload = query.payload as {
          elementId?: UUID;
          changes?: Array<{ path: string; value: unknown }>;
        };
        const changes = payload.changes ?? [];
        const elem = this.state.elements.find((candidate) => candidate.id === payload.elementId);
        const sectionForPath = (path: string): string => {
          const field = path.split('/').filter(Boolean).pop()?.toLowerCase() ?? '';
          if (elem?.type === 'livingentity') {
            if (field.includes('texture') || field.includes('sound')) return 'resources';
            if (['health', 'attackstrength', 'movementspeed', 'armorbasevalue'].includes(field)) return 'attributes';
            if (field.startsWith('on') || field.startsWith('when') || field.endsWith('condition')) return 'events';
            if (field.includes('spawn')) return 'spawning';
          }
          if (elem?.type === 'biome') {
            if (field.includes('texture') || field.includes('sound') || field.includes('music')) return 'resources';
            if (field.includes('temperature') || field.includes('rain') || field.includes('climate')) return 'climate';
            if (field.includes('particle') || field.includes('fog') || field.includes('sky') || field.includes('color')) return 'appearance';
            if (field.includes('spawn') || field.includes('creature') || field.includes('mob')) return 'spawning';
            if (field.includes('tree') || field.includes('feature') || field.includes('structure') || field.includes('generation')) return 'generation';
          }
          if (elem?.type === 'dimension') {
            if (field.includes('texture') || field.includes('sound') || field.includes('music')) return 'resources';
            if (field.includes('fog') || field.includes('sky') || field.includes('cloud') || field.includes('color')) return 'appearance';
            if (field.includes('biome') || field.includes('structure') || field.includes('feature') || field.includes('worldgen') || field.startsWith('generate')) return 'generation';
            if (field.includes('height') || field.includes('scale') || field.includes('portal') || field.includes('skylight') || field.includes('ambientlight')) return 'environment';
          }
          if (elem?.type === 'overlay') {
            if (field === 'components') return 'components';
            if (['sx', 'sy', 'ox', 'oy', 'snapongrid'].includes(field)) return 'layout';
            if (field === 'basetexture') return 'resources';
            if (['priority', 'overlaytarget', 'displaycondition'].includes(field)) return 'behavior';
          }
          if (elem?.type === 'projectile') {
            if (field.includes('texture') || field.includes('sound')) return 'resources';
            if (field.includes('item')) return 'equipment';
            if (field.startsWith('on') || field.startsWith('when')) return 'events';
            if (field.includes('damage') || field.includes('power') || field.includes('speed') || field.includes('knockback')) return 'attributes';
            return 'behavior';
          }
          if (elem?.type === 'villagertrade') {
            if (field === 'villagerprofession' || field === 'trades') return 'equipment';
            return 'behavior';
          }
          return elem && ['livingentity', 'biome', 'dimension', 'gui', 'projectile', 'villagertrade'].includes(String(elem.type)) ? 'advanced' : 'general';
        };
        const sections = [...new Set(changes.map((change) => sectionForPath(change.path)))];
        const portalEnabledWithoutFrame = elem?.type === 'dimension'
          && changes.some((change) => change.path === '/enablePortal' && change.value === true)
          && !changes.some((change) => change.path === '/portalFrame' && Boolean(change.value));
        const conditionalDiagnostics = portalEnabledWithoutFrame
          ? [{
              code: 'FIELD_REQUIRED_BY_CONDITION',
              severity: 'error' as const,
              message: {
                key: 'diagnostic.field_required_by_condition',
                fallback: 'portalFrame is required when enablePortal is enabled.',
                args: { field: 'portalFrame', condition: 'enablePortal' }
              },
              path: `/elements/${payload.elementId}/portalFrame`,
              elementId: payload.elementId ?? null,
              recoverable: true,
              actions: []
            }]
          : [];
        const affectedDomains = elem?.type === 'livingentity'
          ? [...new Set(sections.map((section) =>
              section === 'resources' ? 'client_resources'
                : section === 'attributes' ? 'entity_definition'
                : section === 'events' || section === 'spawning' ? 'entity_behavior'
                : 'element_source'
            ))]
          : elem?.type === 'biome' || elem?.type === 'dimension'
            ? [...new Set(sections.map((section) =>
                section === 'resources' || section === 'appearance' ? 'client_resources'
                  : section === 'generation' || section === 'spawning' || section === 'environment' || section === 'climate'
                    ? 'worldgen'
                    : 'element_source'
              ))]
          : elem?.type === 'gui'
            ? ['ui_layout']
            : elem?.type === 'overlay'
              ? [...new Set(sections.map((section) => section === 'resources' ? 'client_resources' : 'ui_overlay'))]
              : elem?.type === 'projectile'
                ? [...new Set(sections.map((section) => section === 'resources' ? 'client_resources'
                  : section === 'attributes' || section === 'equipment' ? 'entity_definition'
                    : section === 'events' || section === 'behavior' ? 'entity_behavior' : 'element_source'))]
                : elem?.type === 'villagertrade'
                  ? [...new Set(sections.map((section) => section === 'equipment' ? 'element_definition' : 'element_behavior'))]
                  : ['element_source'];
        data = {
          elementId: payload.elementId ?? '',
          baseRevision: revision,
          canApply: conditionalDiagnostics.length === 0,
          changedPaths: changes.map((change) => `/elements/${payload.elementId}${change.path}`),
          candidateValues: Object.fromEntries(changes.map((change) => [change.path, change.value])),
          diagnostics: conditionalDiagnostics,
          semanticSummary: {
            changedFieldCount: changes.length,
            changedFields: changes.map((change) => ({
              path: change.path,
              field: change.path.split('/').filter(Boolean).pop() ?? 'field',
              sectionId: sectionForPath(change.path)
            })),
            sections
          },
          generationImpact: {
            scope: 'element',
            requiresRegeneration: true,
            generatorId: this.state.workbench?.workspace.generator.id ?? 'fabric-1.21.1',
            loader: this.state.workbench?.workspace.generator.loader ?? 'fabric',
            minecraftVersion: this.state.workbench?.workspace.generator.minecraftVersion ?? '1.21.1',
            affectedDomains
          }
        };
        break;
      }
      case 'get_task': {
        const taskPayload = query.payload as { taskId?: UUID; afterLogSequence?: number; sourcePath?: string };
        const taskId = taskPayload.taskId;
        const afterLogSequence = taskPayload.afterLogSequence ?? 0;
        const sourcePath = taskPayload.sourcePath;
        const task = taskId ? this.state.tasks[taskId] : Object.values(this.state.tasks)[0];
        const logs = taskId ? this.state.taskLogs[taskId] || [] : [];
        const diagnostics = taskId ? this.state.taskDiagnostics[taskId] || [] : [];
        const sourceDiagnostic = sourcePath
          ? diagnostics.find((diagnostic) => diagnostic.path === sourcePath)
          : undefined;
        const source = sourceDiagnostic && sourcePath?.startsWith('/src/main/java/') && sourcePath.endsWith('.java')
          ? {
              path: sourcePath,
              language: 'java' as const,
              content: 'package dev.coppertrails.elements;\n\npublic final class CopperLampElement {\n    BROKEN_SYMBOL;\n}\n',
              size: 104,
              line: 42
            }
          : undefined;
        data = {
          task,
          logs: logs.filter((entry) => entry.sequence > afterLogSequence),
          diagnostics,
          ...(source ? { source } : {})
        };
        break;
      }
      case 'preview_datagen_output': {
        const taskId = (query.payload as { taskId?: UUID })?.taskId ?? '';
        const task = this.state.tasks[taskId];
        const published = this.publishedDatagenTasks.has(taskId);
        data = task && task.kind === 'run_datagen' && task.state === 'succeeded' ? {
          taskId,
          sourceRevision: revision,
          currentRevision: revision,
          manifestHash: 'a'.repeat(64),
          files: [{
            path: 'src/generated/resources/data/copper_trails/loot_tables/blocks/copper_marker.json',
            status: published ? 'unchanged' : 'add',
            size: 284,
            sha256: 'b'.repeat(64)
          }],
          changeCount: published ? 0 : 1,
          stale: false,
          published,
          canPublish: !published
        } satisfies DatagenPreview : null;
        break;
      }
      case 'get_history':
        data = {
          currentRevision: revision,
          currentRecoveryPointId: this.state.currentRecoveryPointId,
          recoveryPoints: this.state.recoveryPoints
        };
        break;
      case 'get_diff':
        data = this.state.historyComparison;
        break;
      case 'preview_recovery_restore': {
        const recoveryPointId = (query.payload as { recoveryPointId?: string })?.recoveryPointId ?? '';
        data = {
          recoveryPointId,
          baseRevision: revision,
          changes: this.state.historyComparison?.changes ?? []
        };
        break;
      }
      case 'list_operation_approvals':
        data = { items: this.state.operationApprovals };
        break;
    }

    return {
      messageType: 'query_result',
      schemaVersion: query.schemaVersion,
      requestId: query.requestId,
      workspaceId,
      operation: query.operation,
      status: 'succeeded',
      revision,
      data: data as T,
      diagnostics: []
    };
  }

  public elevatePermission(profile: PermissionProfile) {
    if (this.state.workbench) {
      this.state.workbench.permission.profile = profile;
      // A fresh workbench projection after elevation no longer carries the
      // permission-denied diagnostics.
      this.state.diagnostics = this.state.diagnostics.filter(
        (d) => d.code !== 'PERMISSION_PROFILE_DENIED'
      );
      if (this.state.viewportState === 'permission_denied') {
        this.state.viewportState = 'ready';
      }
      this.notifyState();
    }
  }

  public reconcileRecovery() {
    this.state.recoveryState = null;
    this.state.viewportState = 'ready';
    this.notifyState();
  }

  public simulateConflict() {
    this.state.viewportState = 'conflict';
    this.notifyState();
  }
}
