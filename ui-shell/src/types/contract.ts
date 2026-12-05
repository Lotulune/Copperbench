/**
 * UI-Core v1.0 TypeScript Contract Definitions
 * Strictly aligned with ui-core/schemas/v1.0 JSON Schema specification
 */

export type UUID = string;
export type Revision = number;
export type Timestamp = string;

export interface LocalizedText {
  key: string;
  fallback: string;
  args?: Record<string, string | number | boolean | null>;
}

export interface AssetMoveReferenceRewrite {
  sourceAssetId: string;
  sourcePath: string;
  sourceSha256: string;
  sourcePointer: string;
  oldRawValue: string;
  newRawValue: string;
  kind: 'JSON_STRING' | 'RESOURCE_ID' | 'FILE_PATH';
}

export interface AssetMovePreview {
  sourceAssetId: string;
  sourceRelativePath: string;
  sourceSha256: string;
  category: AssetProjectionCategory;
  targetRelativePath: string;
  targetAssetId: string;
  referenceCount: number;
  rewrites: AssetMoveReferenceRewrite[];
  canApply: boolean;
  issueCodes: string[];
  planToken: string;
  expiresAt: string;
}

/** The reviewed impact of deleting assets; see preview_asset_delete. */
export interface AssetDeletePreview {
  entries: Array<{
    assetId: string;
    relativePath: string;
    sha256: string;
    category: AssetProjectionCategory;
    size: number;
    inboundReferences: number;
    workspaceReferenceCount: number;
    safeUnused: boolean;
    issueCodes: string[];
  }>;
  affectedReferences: Array<{ sourceAssetId: string; sourcePath: string; sourcePointer: string; rawValue: string; targetPath: string }>;
  canApply: boolean;
  /** True unless every asset is an assessed cleanup candidate and no reference breaks. */
  requiresReferenceConfirmation: boolean;
  issueCodes: string[];
  deleteCount: number;
  totalSize: number;
  planToken: string;
  expiresAt: string;
}

export interface WorkspacePlanReviewObject {
  kind: string;
  elementId?: UUID;
  type?: string;
  name?: string;
  displayName?: string;
  registry?: string;
  beforeCount?: number;
  afterCount?: number;
  changedProperties?: string[];
}

export interface WorkspacePlanReview {
  summary: {
    operationCount: number;
    affectedObjectCount: number;
    affectedElementCount: number;
    affectedRegistryCount: number;
    createCount: number;
    updateCount: number;
    deleteCount: number;
    changedPathCount: number;
    scope: 'single_object' | 'multi_object';
    highImpact: boolean;
  };
  operationGroups: Array<{ operation: WorkspacePlanOperation; count: number }>;
  affectedObjects: WorkspacePlanReviewObject[];
  changedPaths: string[];
}

export type ProcedureRefactorRequest =
  | { kind: 'extract_node'; elementId: UUID; nodeId: UUID; newProcedureName: string }
  | { kind: 'replace_call_target'; sourceProcedureId: UUID; targetProcedureId: UUID }
  | { kind: 'replace_resource_target'; sourceResource: string; targetResource: string };

export type ActionHintKind =
  | 'retry'
  | 'refresh'
  | 'open_field'
  | 'open_asset'
  | 'open_source'
  | 'open_logs'
  | 'open_procedure_node'
  | 'preview_repair'
  | 'request_permission'
  | 'dismiss';

export interface ActionHint {
  id: string;
  label: LocalizedText;
  kind: ActionHintKind;
  target?: string | null;
  payload?: Record<string, unknown> | null;
}

export interface Diagnostic {
  code: string;
  severity: 'info' | 'warning' | 'error';
  message: LocalizedText;
  path: string | null;
  elementId?: UUID | null;
  recoverable: boolean;
  actions: ActionHint[];
}

export interface DiagnosticCounts {
  error: number;
  warning: number;
  info: number;
}

export interface GeneratorTarget {
  id: string;
  /** `unknown` only for an adopted Gradle project whose loader could not be read. */
  loader: 'fabric' | 'neoforge' | 'resource_pack' | 'data_pack' | 'unknown';
  minecraftVersion: string;
  displayName: string;
  state: 'ready' | 'partial' | 'missing' | 'outdated' | 'incompatible';
}

export interface WorkspaceLock {
  state: 'write_available' | 'read_only' | 'locked_elsewhere';
  holder: string | null;
}

export interface GradleProjectSummary {
  modId: string | null;
  /** Gradle path of the included module that is the mod, such as ":mod"; absent when the root project is the mod. */
  module?: string;
  problems: { code: string; message: string }[];
}

export interface WorkspaceSummary {
  id: UUID;
  name: string;
  kind: 'mod' | 'resource_pack' | 'data_pack' | 'gradle_project';
  revision: Revision;
  dirty: boolean;
  generator: GeneratorTarget;
  /** Identification results; present only for an adopted Gradle project. */
  gradleProject?: GradleProjectSummary;
  lock: WorkspaceLock;
  compatibility: {
    mode: 'native' | 'upstream' | 'partial';
    unknownDataPreserved: boolean;
  };
}

export type PermissionProfile = 'read_only' | 'workspace' | 'full_access';

export interface PermissionProjection {
  profile: PermissionProfile;
  canRequestElevation: boolean;
  protectedOperationsAlwaysConfirm: boolean;
}

export interface ConnectionProjection {
  core: 'connected' | 'reconnecting' | 'disconnected';
  network: 'online' | 'offline' | 'limited';
  bridge: 'ready' | 'degraded' | 'recovery_required';
}

export interface CapabilityDecision {
  id: string;
  availability: 'available' | 'partial' | 'unavailable';
  reasonCode: string | null;
  message: LocalizedText | null;
  affectedPaths: string[];
}

export type ModElementType =
  | 'block' | 'item' | 'recipe' | 'procedure' | 'function' | 'loottable' | 'achievement'
  | 'armor' | 'armortrim' | 'tool' | 'itemextension' | 'attribute' | 'bannerpattern'
  | 'command' | 'damagetype' | 'enchantment' | 'gamerule' | 'keybind' | 'painting' | 'particle'
  | 'potion' | 'potioneffect' | 'tab' | 'villagerprofession' | 'villagertrade'
  | 'biome' | 'dimension' | 'feature' | 'fluid' | 'plant' | 'structure' | 'livingentity'
  | 'specialentity' | 'projectile' | 'gui' | 'overlay' | 'code';

export const ALL_MOD_ELEMENT_TYPES: ModElementType[] = [
  'block', 'item', 'recipe', 'procedure', 'function', 'loottable', 'achievement', 'armor', 'armortrim', 'tool',
  'itemextension', 'attribute', 'bannerpattern', 'command', 'damagetype', 'enchantment', 'gamerule', 'keybind',
  'painting', 'particle', 'potion', 'potioneffect', 'tab', 'villagerprofession', 'villagertrade', 'biome', 'dimension',
  'feature', 'fluid', 'plant', 'structure', 'livingentity', 'specialentity', 'projectile', 'gui', 'overlay', 'code'
];

export interface ModElementSummary {
  id: UUID;
  type: ModElementType | string;
  name: string;
  identity?: {
    internalName: string;
    registryName: string;
    source: 'generator_definition';
    namespace?: string;
    resourceId?: string;
  };
  displayName: string;
  state: 'valid' | 'invalid' | 'draft' | 'unsupported';
  ownership: 'generated' | 'manual' | 'mixed';
  updatedAt: Timestamp;
  firstParty?: boolean;
  diagnostics: DiagnosticCounts;
}

export interface TaskSummary {
  id: UUID;
  kind: 'validate' | 'generate' | 'build' | 'export' | 'run_client' | 'run_server' | 'run_datagen' | 'run_gametest' | 'prepare_game_tests' | 'import';
  state: 'queued' | 'running' | 'succeeded' | 'failed' | 'cancelled';
  cancellable: boolean;
  progress: number | null;
  stage: LocalizedText;
  startedAt: Timestamp;
  completedAt?: Timestamp | null;
  diagnostics: DiagnosticCounts;
  sourceSnapshot?: { sha256: string; fileCount: number; bytes: number; manifestPath: string };
  verification?: GameTestVerification;
  verifiedExport?: {
    exportDirectory: string; artifactSha256: string; status: 'passed_current_input' | 'passed_historical_input';
    /** Already present in the frozen Core receipt. Optional here for readable older task history. */
    environment?: Record<string, unknown>;
  };
  resultObservation?: 'unconfirmed_after_session_loss';
  gameTestSetup?: { state: string; configurationPath: string; starterScope?: 'mod_loading_only'; createdPaths?: string[] };
}

export interface GameTestVerification {
  schemaVersion: '1.0';
  status: 'pending' | 'passed' | 'failed';
  reasonCode: string;
  discovered: number; executed: number; passed: number; failed: number; skipped: number;
  frameworkTests?: number; acceptanceExecuted?: number;
  cases: { name: string; className: string; status: 'passed' | 'failed' | 'skipped'; message?: string; scope?: 'framework' | 'acceptance' }[];
  artifactSha256?: string; artifactPath?: string; verificationPath?: string; reportPath?: string;
  sourceSnapshot?: TaskSummary['sourceSnapshot'];
  sourceCurrentAtCompletion?: boolean;
  mode?: 'workspace' | 'packaged_jar';
}

export type TaskCapability = 'create' | 'edit' | 'build' | 'test' | 'run_client' | 'run_server' | 'restore';
export interface TaskAuthorizationRequest {
  label: string; root: string; capabilities: TaskCapability[]; ttlSeconds: number; serverEulaAccepted: boolean;
}
export interface TaskAuthorization {
  schemaVersion: '1.0'; id: UUID; label: string; root: string; capabilities: TaskCapability[];
  issuedAt: Timestamp; expiresAt: Timestamp; serverEulaAccepted: boolean; revoked: boolean; active: boolean;
}

export interface ElementCounts {
  total: number;
  valid: number;
  invalid: number;
  draft: number;
  unsupported: number;
}

export interface WorkspaceHealthProjection {
  revision: Revision;
  elements: ElementCounts;
  diagnostics: {
    scope?: 'workspace_current';
    collectionState?: 'complete' | 'partial';
    snapshotId?: string;
    items?: Diagnostic[];
    total: number;
    error: number;
    warning: number;
    info: number;
  };
  references: {
    edgeCount: number;
    danglingCount: number;
    diagnostics: Diagnostic[];
  };
  assets: {
    indexed: boolean;
    reasonCode?: string;
    summary?: AssetProjectionHealthSummary;
    diagnostics?: Diagnostic[];
  };
  generator: {
    generator: GeneratorTarget;
    status: TrackStatus;
    reasonCode: string;
    generatable: boolean;
  };
  risk: {
    loaderMigration: {
      requiresUserApproval: boolean;
      copyOnly: boolean;
      availableTargetGeneratorIds: string[];
      availableTargetCount: number;
    };
    aiBatchChanges: {
      reviewModel: 'workspace_plan';
      maxOperations: number;
      highImpactOperationThreshold: number;
      highImpactObjectThreshold: number;
    };
  };
  tasks: {
    activeCount: number;
    recentFailureScope: 'current_session';
    recentFailed: Array<TaskSummary & { observedAt: Timestamp }>;
  };
  recovery: {
    available: boolean;
    reasonCode?: string;
    recoveryPointCount: number;
    currentRecoveryPointId: string | null;
    currentStateMatchesRecoveryPoint: boolean;
  };
}

export interface WorkbenchProjection {
  workspace: WorkspaceSummary;
  permission: PermissionProjection;
  connection: ConnectionProjection;
  elementCounts: ElementCounts;
  activeTasks: TaskSummary[];
  recentTasks?: TaskSummary[];
  capabilities: CapabilityDecision[];
  recentElements: ModElementSummary[];
}

export interface ModElementListProjection {
  items: ModElementSummary[];
  page: number;
  pageSize: number;
  total: number;
  nextCursor?: string | null;
  availableTypes: ModElementType[];
}

export interface ProcedureNode {
  id: UUID;
  type: string;
  kind: 'statement' | 'value';
  x: number;
  y: number;
  fields: Record<string, string | number | boolean>;
  inputs: Record<string, UUID>;
  next: UUID | null;
  unknown: boolean;
  rawPayload?: string;
}

export interface ProcedureDependency {
  id: UUID;
  kind: 'variable' | 'procedure' | 'context' | string;
  name: string;
  dataType: string;
  target: string;
}

export interface ProcedureIr {
  schemaVersion: '1.0';
  trigger: string;
  nodes: ProcedureNode[];
  dependencies: ProcedureDependency[];
  unknownRoot?: Record<string, unknown>;
}

export interface ProcedureNodeCatalogItem {
  type: string;
  category: string;
  label: LocalizedText;
  output: string;
  availability: 'available' | 'unavailable';
  reasonCode?: string | null;
}

export interface ProcedureSymbols {
  variables: Array<{
    nodeId: UUID;
    name: string;
    access: 'read' | 'write';
    registryEntryId: UUID | null;
    dataType: string | null;
    scope: string | null;
  }>;
  availableVariables: Array<{ id: UUID; name: string; dataType: string; scope: string }>;
  availableProcedures: Array<{ id: UUID; name: string; displayName: string }>;
  resources: Array<{ nodeId: UUID; kind: string; target: string }>;
  calls: Array<{ nodeId: UUID; target: string; targetId: UUID | null; targetName: string }>;
  stats: { variableCount: number; resourceCount: number; callCount: number };
}

export interface ProcedureEditorProjection {
  element: ModElementSummary;
  baseRevision: Revision;
  readOnly: boolean;
  ir: ProcedureIr;
  nodeCatalog: ProcedureNodeCatalogItem[];
  /** Optional for compatibility with older hosts. Never infer external trigger IDs when absent. */
  triggerCatalog?: Array<{ id: string; label: LocalizedText; dependencies: Array<{ name: string; type: string }> }>;
  symbols: ProcedureSymbols;
  sourcePreview: string;
  sourceOwnership: 'generated' | 'manual' | 'mixed';
  references: WorkspaceReferenceProjection;
  relationships: ProcedureRelationships;
  diagnostics?: Diagnostic[];
}

export interface ProcedureChangePreview {
  elementId: UUID;
  baseRevision: Revision;
  canSaveDraft: boolean;
  canGenerate: boolean;
  candidateIr: ProcedureIr;
  sourcePreview: string;
  diagnostics: Diagnostic[];
  changedPaths: string[];
}

export type ProcedureEdit = Record<string, unknown> & { operation: string };

export interface WorkspaceReferenceNode {
  id: UUID;
  kind: 'element' | 'registry';
  type: string;
  name: string;
  displayName: string;
}

export interface WorkspaceReferenceEdge {
  id: UUID;
  sourceId: UUID;
  sourcePath: string;
  target: string;
  targetId: UUID | null;
  kind: string;
  resolution?: 'resolved' | 'external' | 'ambiguous' | 'missing' | 'type_mismatch';
  sourceKind?: string;
  sourceType?: string;
  sourceName?: string;
  sourceDisplayName?: string;
  targetKind?: string | null;
  targetType?: string | null;
  targetName?: string;
  targetDisplayName?: string | null;
  direction?: 'inbound' | 'outbound';
}

export interface WorkspaceReferenceProjection {
  revision: Revision;
  nodes: WorkspaceReferenceNode[];
  edges: WorkspaceReferenceEdge[];
  diagnostics: Diagnostic[];
  stats: { indexedElements: number; edgeCount: number; incremental: boolean };
}

export interface ProcedureRelationships {
  inbound: WorkspaceReferenceEdge[];
  outbound: WorkspaceReferenceEdge[];
  stats: {
    inboundCount: number;
    outboundCount: number;
    totalCount: number;
    byKind: Record<string, number>;
  };
}

export interface RegistryEntry {
  id: UUID;
  kind: 'variable' | 'tag' | 'language_key' | 'sound';
  name?: string;
  key?: string;
  dataType?: string;
  scope?: string;
  namespace?: string;
  category?: string;
  value?: unknown;
  members?: string[];
  translations?: Record<string, string>;
  /** Sound events: files named relative to sounds/ without .ogg. */
  files?: string[];
  subtitle?: string;
  support?: { state: string; reasonCode: string };
}

export interface WorkspaceRegistriesProjection {
  registries?: {
    variables: RegistryEntry[];
    tags: RegistryEntry[];
    languageKeys: RegistryEntry[];
    sounds?: RegistryEntry[];
  };
  variables?: RegistryEntry[];
  tags?: RegistryEntry[];
  languageKeys?: RegistryEntry[];
  registry?: 'variables' | 'tags' | 'languageKeys' | 'sounds';
  items?: Array<Partial<RegistryEntry>>;
  total?: number;
  pageSize?: number;
  nextCursor?: string | null;
  languageStats: {
    keyCount: number;
    languageCount: number;
    missingTranslationCount: number;
    duplicateKeyCount: number;
  };
  stableIds: boolean;
  referenceAwareRename: boolean;
}

export interface RegistryRenamePreview {
  entryId: UUID;
  registry: 'variables' | 'tags' | 'languageKeys';
  oldName: string;
  newName: string;
  references: WorkspaceReferenceProjection;
  impactedElementCount: number;
  canApply: boolean;
}

export interface FieldOption {
  value: string | number | boolean;
  label: LocalizedText;
  disabled: boolean;
  reason?: LocalizedText | null;
}

export interface EditorField {
  path: string;
  label: LocalizedText;
  help?: LocalizedText | null;
  control:
    | 'text'
    | 'textarea'
    | 'json'
    | 'number'
    | 'toggle'
    | 'select'
    | 'resource_reference'
    | 'procedure_reference'
    | 'element_reference'
    | 'element_reference_list'
    | 'structured_list';
  required: boolean;
  readOnly: boolean;
  value: unknown;
  options: FieldOption[];
  referenceTypes?: ModElementType[];
  resourceType?: string;
  itemFields?: EditorField[];
  itemTemplate?: Record<string, unknown>;
  constraints?: {
    min?: number;
    max?: number;
    step?: number;
    minLength?: number;
    maxLength?: number;
    pattern?: string;
  };
  condition?: {
    operator: 'any_truthy';
    paths: string[];
    expressions?: string[];
  };
  diagnostics: Diagnostic[];
}

export interface EditorSection {
  id: string;
  title: LocalizedText;
  fields: EditorField[];
}

export interface ModElementEditorProjection {
  element: ModElementSummary;
  sections: EditorSection[];
  capabilities: CapabilityDecision[];
  configuration?: {
    status: 'consistent' | 'drift' | 'unverified';
    generationState?: 'pending' | 'ready';
    differences?: { path: string; declared: unknown; effective: unknown }[];
    planOperations?: Record<'adopt_definition' | 'reapply_declared', Omit<WorkspacePlanStep, 'plannedId'>>;
  };
}

export interface ModElementChangePreview {
  elementId: UUID;
  baseRevision: Revision;
  canApply: boolean;
  changedPaths: string[];
  candidateValues: Record<string, unknown>;
  diagnostics: Diagnostic[];
  semanticSummary?: {
    changedFieldCount: number;
    changedFields: Array<{
      path: string;
      field: string;
      sectionId: string;
    }>;
    sections: string[];
  };
  generationImpact?: {
    scope: 'element' | string;
    requiresRegeneration: boolean;
    generatorId: string;
    loader: string;
    minecraftVersion: string;
    affectedDomains: string[];
  };
}

export interface TaskLogEntry {
  sequence: number;
  timestamp: Timestamp;
  level: 'info' | 'warning' | 'error';
  text: string;
}

export interface TaskProjection {
  task: TaskSummary;
  logs: TaskLogEntry[];
  diagnostics: Diagnostic[];
  source?: TaskSourcePreview | null;
}

export interface TaskSourcePreview {
  path: string;
  language: 'java';
  content: string;
  size: number;
  line: number;
}

export type RecoveryPointActor = 'ui' | 'mcp' | 'headless' | 'legacy_ui' | 'system';

export interface RecoveryPoint {
  id: string;
  label: string;
  actor: RecoveryPointActor;
  taskId: string;
  source?: 'manual' | 'automation' | 'workspace_plan' | 'procedure' | 'asset' | 'datagen' | 'registry' | 'blockbench' | 'restore_safety';
  createdAt: Timestamp;
}

export interface HistoryProjection {
  currentRevision: Revision;
  currentRecoveryPointId: string | null;
  recoveryPoints: RecoveryPoint[];
  total?: number;
  pageSize?: number;
  nextCursor?: string | null;
}

export interface WorkspaceChange {
  type: 'add' | 'modify' | 'delete' | 'rename' | 'copy';
  path: string;
  objectKind?: 'workspace' | 'mod_element' | 'asset';
  objectName?: string;
  fieldChanges?: {
    type: 'add' | 'modify' | 'delete';
    pointer: string;
  }[];
}

export interface HistoryComparison {
  fromRecoveryPointId: string;
  toRecoveryPointId: string;
  baseRevision: Revision;
  changes: WorkspaceChange[];
}

export interface RecoveryRestorePreview {
  recoveryPointId: string;
  baseRevision: Revision;
  changes: WorkspaceChange[];
}

export type ProtectedOperation =
  | 'delete_workspace'
  | 'overwrite_workspace'
  | 'export_credentials'
  | 'external_publish'
  | 'enable_java_plugin'
  | 'update_java_plugin'
  | 'relax_mcp_binding';

export interface OperationApproval {
  id: UUID;
  operation: ProtectedOperation;
  title: LocalizedText;
  requestedBy: RecoveryPointActor;
  requestedAt: Timestamp;
  risk: 'high' | 'critical';
  affectedPaths: string[];
  canApprove: boolean;
  policyCode: string;
}

export interface OperationApprovalListProjection {
  items: OperationApproval[];
}

/* =========================================================================
 * Command Payloads
 * ========================================================================= */

export interface CreateWorkspacePayload {
  clientMutationId: UUID;
  generatorId: string;
  modName: string;
  modId: string;
  packageName?: string;
  workspaceFolderPath: string;
  /** Absolute path to an existing data pack ZIP; data pack generators only. */
  importArchivePath?: string;
  version?: string;
  userApproved: boolean;
}

/** What a data pack ZIP holds, as the desktop picker inspects it and as create_workspace reports it. */
export interface DataPackArchiveInspection {
  root: string;
  packFormat?: unknown;
  minFormat?: unknown;
  maxFormat?: unknown;
  supportedFormats?: unknown;
  description: string | null;
  suggestedGeneratorId: string | null;
  /** Bundled data pack generators whose pack format the pack declares, newest first. */
  supportedGeneratorIds: string[];
  namespaces: string[];
  suggestedModId: string | null;
  dataFiles: number;
  packIcon: boolean;
  skipped: string[];
  droppedMetadata: string[];
}

export interface DataPackImport extends DataPackArchiveInspection {
  importedFiles: number;
  formatSupported: boolean;
  contentIssues: { code: string; path?: string | null; message: string }[];
}

export interface CreateModElementPayload {
  clientMutationId: UUID;
  elementType: ModElementType;
  name: string;
  initialValues: Record<string, unknown>;
}

export interface FieldChange {
  path: string;
  value: unknown;
}

export interface UpdateModElementPayload {
  clientMutationId: UUID;
  elementId: UUID;
  changes: FieldChange[];
}

export interface DeleteModElementPayload {
  clientMutationId: UUID;
  elementId: UUID;
}

export interface WorkspaceTaskPayload {
  clientMutationId: UUID;
  scope: 'workspace' | 'selection';
  elementIds?: UUID[];
}

export interface CancelTaskPayload {
  clientMutationId: UUID;
  taskId: UUID;
}

export interface DatagenFilePreview {
  path: string;
  status: 'add' | 'modify' | 'unchanged';
  size: number;
  sha256: string;
}

export interface DatagenPreview {
  taskId: UUID;
  sourceRevision: Revision;
  currentRevision: Revision;
  manifestHash: string;
  files: DatagenFilePreview[];
  changeCount: number;
  stale: boolean;
  published: boolean;
  canPublish: boolean;
  changedPaths?: string[];
}

export interface PublishDatagenPayload {
  clientMutationId: UUID;
  taskId: UUID;
  manifestHash: string;
}

export interface CreateRecoveryPointPayload {
  clientMutationId: UUID;
  label: string;
}

export interface RestoreRecoveryPointPayload {
  clientMutationId: UUID;
  recoveryPointId: string;
  userApproved: true;
}

export interface ResolveOperationApprovalPayload {
  clientMutationId: UUID;
  approvalId: UUID;
  decision: 'approve' | 'deny';
}

export interface ExecuteLoaderMigrationPayload {
  clientMutationId: UUID;
  targetGeneratorId: string;
  outputName: string;
  userApproved: boolean;
}

export interface ImportUpstreamWorkspacePayload {
  clientMutationId: UUID;
  sourceWorkspacePath: string;
  outputName: string;
  userApproved: boolean;
}

export interface CreatePublishBatchPayload {
  clientMutationId: UUID;
  name: string;
  sourceDirectory: string;
  output: string;
}

export interface PrepareResourcePackClientPayload {
  clientMutationId: UUID;
  sourceDirectory: string;
  zipFileName: string;
}

export type WorkspacePlanOperation =
  | 'create_mod_element'
  | 'update_mod_element'
  | 'delete_mod_element'
  | 'update_procedure'
  | 'create_registry_entry'
  | 'update_registry_entry'
  | 'delete_registry_entry'
  | 'rename_registry_entry';

export interface WorkspacePlanStep {
  operation: WorkspacePlanOperation;
  payload: Record<string, unknown>;
  plannedId?: UUID;
}

export interface WorkspacePlanPermission {
  currentProfile: PermissionProfile;
  requiredProfile: 'workspace';
  allowed: boolean;
}

export interface WorkspacePlan {
  schemaVersion: '1.0';
  workspaceId: UUID;
  baseRevision: Revision;
  idempotencyKey: string;
  requireRecoveryPoint: boolean;
  operations: WorkspacePlanStep[];
  operationCount: number;
  targetDigest: string;
  semanticDiff: Record<string, unknown>[];
  changedPaths: string[];
  review: WorkspacePlanReview;
  permission: WorkspacePlanPermission;
  safety: {
    requiresRecoveryPoint: boolean;
    recoveryPointAvailable: boolean;
    ready: boolean;
  };
  planId: string;
  planToken: string;
  currentRevision?: Revision;
  alreadyApplied?: boolean;
  wouldApply?: boolean;
}

export interface WorkspacePlanRequestPayload {
  expectedRevision: Revision;
  idempotencyKey: string;
  requireRecoveryPoint?: boolean;
  operations: Array<Omit<WorkspacePlanStep, 'plannedId'>>;
}

export interface WorkspacePlanEnvelopePayload {
  plan: WorkspacePlan;
}

export interface ApplyWorkspacePlanPayload extends WorkspacePlanEnvelopePayload {
  clientMutationId: UUID;
}

export type CommandOperation =
  | 'update_workspace_file'
  | 'prepare_game_tests'
  | 'create_task_authorization'
  | 'revoke_task_authorization'
  | 'create_workspace'
  | 'create_mod_element'
  | 'update_mod_element'
  | 'delete_mod_element'
  | 'update_procedure'
  | 'create_registry_entry'
  | 'update_registry_entry'
  | 'delete_registry_entry'
  | 'rename_registry_entry'
  | 'apply_workspace_plan'
  | 'validate_workspace'
  | 'generate_workspace'
  | 'build_workspace'
  | 'export_workspace'
  | 'run_client'
  | 'run_server'
  | 'run_datagen'
	| 'publish_datagen_output'
  | 'run_gametest'
  | 'cancel_task'
  | 'create_recovery_point'
  | 'restore_recovery_point'
  | 'resolve_operation_approval'
  | 'execute_loader_migration'
  | 'import_upstream_workspace'
  | 'create_publish_batch'
  | 'prepare_resource_pack_client'
  | 'import_asset'
  | 'import_asset_batch'
  | 'begin_blockbench_task'
  | 'finish_blockbench_task'
  | 'cancel_blockbench_task'
  | 'import_blockbench_task'
  | 'recover_blockbench_import'
  | 'bind_blockbench_model'
  | 'move_asset'
  | 'delete_asset';

export interface Command<T = unknown> {
  messageType: 'command';
  schemaVersion: '1.0';
  requestId: UUID;
  workspaceId: UUID;
  expectedRevision: Revision;
  operation: CommandOperation;
  payload: T;
}

/* =========================================================================
 * Command Result
 * ========================================================================= */

export type CommandResultStatus =
  | 'committed'
  | 'accepted'
  | 'completed'
  | 'rejected'
  | 'failed'
  | 'cancelled';

export interface RevisionConflict {
  expectedRevision: Revision;
  actualRevision: Revision;
  changedPaths: string[];
}

export interface PermissionDenial {
  currentProfile: PermissionProfile;
  requiredProfile: PermissionProfile;
  approvalRequired: boolean;
  protectedOperation: boolean;
}

export interface CommandResultData {
  relativePath?: string;
  sha256?: string;
  size?: number;
  changed?: boolean;
  element?: ModElementSummary;
  elementId?: UUID;
  entry?: RegistryEntry;
  entryId?: UUID;
  oldName?: string;
  changedElementIds?: UUID[];
  references?: WorkspaceReferenceProjection;
  recoveryPoint?: RecoveryPoint;
  recoveryPointId?: string;
  changedPaths?: string[];
  approvalId?: UUID;
  decision?: 'approve' | 'deny';
  complete?: boolean;
  targetDirectory?: string | null;
  sourceHash?: string;
  sourceUnchanged?: boolean;
  kind?: string;
  sourceGeneratorId?: string;
  targetGeneratorId?: string;
  items?: MigrationItem[];
  blockedCount?: number;
  lostCount?: number;
  manualCount?: number;
  semanticComparison?: MigrationSemanticComparison | null;
  batch?: PublishBatch;
  zipRelativePath?: string;
  packFormat?: number;
  optionsRelativePath?: string;
  readyForClient?: boolean;
  clientLaunched?: boolean;
  workspaceFile?: string;
  generatorId?: string;
  modId?: string;
  imported?: DataPackImport;
  taskId?: UUID;
  sourceRevision?: Revision;
  currentRevision?: Revision;
  manifestHash?: string;
  files?: DatagenFilePreview[];
  changeCount?: number;
  stale?: boolean;
  published?: boolean;
  canPublish?: boolean;
  planId?: string;
  idempotencyKey?: string;
  operationCount?: number;
  targetDigest?: string;
  semanticDiff?: Record<string, unknown>[];
  idempotentReplay?: boolean;
  asset?: AssetProjectionAsset;
  assets?: AssetProjectionAsset[];
  conflict?: 'CREATE' | 'IDENTICAL' | 'REPLACE';
  health?: AssetProjectionHealthSummary;
  importedCount?: number;
  skippedIdenticalCount?: number;
  createCount?: number;
  replaceCount?: number;
  sourceRelativePath?: string;
  targetRelativePath?: string;
  rewrittenReferences?: number;
}

export interface CommandResult {
  messageType: 'command_result';
  schemaVersion: '1.0';
  requestId: UUID;
  workspaceId: UUID;
  operation: CommandOperation;
  status: CommandResultStatus;
  newRevision: Revision;
  recoveryPointId?: UUID | null;
  task?: TaskSummary | null;
  data?: CommandResultData | null;
  diagnostics: Diagnostic[];
  conflict?: RevisionConflict | null;
  denial?: PermissionDenial | null;
}

/* =========================================================================
 * Query & Query Result
 * ========================================================================= */

export type QueryOperation =
  | 'list_workspace_files'
  | 'read_workspace_file'
  | 'get_workspace_source_index'
  | 'list_task_authorizations'
  | 'get_workspace_environment'
  | 'get_workspace_doctor'
  | 'preview_generation'
  | 'get_mod_element_field_contract'
  | 'get_field_reference_options'
  | 'get_blockbench_environment'
  | 'get_blockbench_task'
  | 'list_blockbench_tasks'
  | 'preview_blockbench_import'
  | 'get_workbench'
  | 'get_workspace_health'
  | 'list_new_workspace_generators'
  | 'list_assets'
  | 'get_asset_preview'
  | 'preview_asset_import'
  | 'preview_asset_import_batch'
  | 'preview_asset_move'
  | 'preview_asset_delete'
  | 'list_mod_elements'
  | 'get_mod_element_editor'
  | 'get_element_visual_preview'
  | 'preview_mod_element_change'
  | 'get_procedure_editor'
  | 'preview_procedure_change'
  | 'get_workspace_references'
  | 'list_workspace_registries'
  | 'preview_registry_rename'
	| 'plan_procedure_refactor'
	| 'plan_workspace_changes'
	| 'preview_workspace_plan'
	| 'preview_datagen_output'
  | 'get_task'
  | 'get_history'
  | 'get_diff'
  | 'preview_recovery_restore'
  | 'list_operation_approvals'
  | 'get_version_tracks'
  | 'get_release_notes'
  | 'preview_loader_migration'
  | 'preview_upstream_import'
  | 'list_publish_batches'
  | 'list_installed_plugins'
  | 'get_element_coverage'
  | 'get_upstream_tools';

export interface WorkspaceSourceFile {
  relativePath: string;
  name: string;
  language: string;
  size: number;
  ownership: 'manual' | 'generated';
  editable: boolean;
  reasonCode: string | null;
}

export interface WorkspaceSourceContent extends WorkspaceSourceFile {
  content: string;
  sha256: string;
}

export interface WorkspaceSourceFiles {
  files: WorkspaceSourceFile[];
  total: number;
  nextOffset: number | null;
  truncated: boolean;
  maxFileBytes: number;
}

export interface WorkspaceSourceIndex {
  skippedFiles?: number;
  entries: Array<{
    id: string;
    kind: 'entrypoint' | 'registration' | 'resource_reference';
    relativePath: string;
    line: number;
    symbol: string;
    evidence: string;
    resourceId?: string;
  }>;
  scannedFiles: number;
  truncated: boolean;
}

/** Replace an existing file with the hash from a current read, or add a hand-written file with createNew. */
export type UpdateWorkspaceFilePayload = {
  clientMutationId: UUID;
  relativePath: string;
  content: string;
} & ({ expectedSha256: string; createNew?: false } | { createNew: true });

export interface ElementCoverage {
  schemaVersion: '1.0';
  firstPartySlice: string[];
  unsupportedInNewUi: string[];
  bedrockAddonNotApplicable: string[];
  appliesToGenerators: string;
  notes: string;
}

export interface UpstreamTool {
  id: string;
  upstream: string;
  surface: 'new_ui' | 'legacy_window' | 'unsupported' | 'not_applicable';
  notes: string;
}

export interface UpstreamToolCatalogProjection {
  schemaVersion: '1.0';
  notes: string;
  tools: UpstreamTool[];
}

export interface InstalledPlugin {
  pluginId: string;
  path: string;
  firstParty: boolean;
  level: 'A' | 'B' | 'C' | 'X';
  route: string;
  containsJavaCode: boolean;
  versionSupported: boolean;
  displayName?: string;
  version?: string;
  sha256?: string;
  limitations?: string[];
}

export interface InstalledPluginInventory {
  plugins: InstalledPlugin[];
  scannedRoots: string[];
  loadsJava: boolean;
}

export interface PreviewLoaderMigrationPayload {
  targetGeneratorId: string;
}

export interface PreviewUpstreamImportPayload {
  sourceWorkspacePath: string;
}

/* =========================================================================
 * U3 Domain Projections (Tracks, Migration, Batches)
 * ========================================================================= */

export type TrackStatus = 'supported' | 'preview' | 'unavailable' | 'coincides';
export type TrackId =
  | 'latest_stable'
  | 'previous_stable'
  | 'minecraft_1_21_1'
  | 'minecraft_1_20_1'
  | 'resource_pack'
  | 'data_pack';
export type LoaderType = 'fabric' | 'neoforge' | 'resource_pack' | 'data_pack';

export interface TrackLoader {
  loader: LoaderType;
  generatorId: string;
  minecraftVersion: string;
  status: TrackStatus;
  pluginId: string | null;
  reasonCode: string;
  notes: string;
}

export interface VersionTrack {
  id: TrackId;
  minecraftVersion: string;
  displayName: string;
  dynamic: boolean;
  loaders: TrackLoader[];
}

export interface CurrentWorkspaceTrackOverlay {
  generator: GeneratorTarget;
  status: TrackStatus;
  reasonCode: string;
  generatable: boolean;
}

export interface VersionTracksProjection {
  schemaVersion: '1.0';
  latestMinecraftVersion: string;
  previousMinecraftVersion: string;
  tracks: VersionTrack[];
  currentWorkspace?: CurrentWorkspaceTrackOverlay;
}

export interface NewWorkspaceGenerator {
  generatorId: string;
  loader: LoaderType;
  minecraftVersion: string;
  trackId: TrackId;
  displayName: string;
  dynamic: boolean;
  available: boolean;
  workspaceGeneratorName: string;
}

export interface NewWorkspaceGeneratorCatalog {
  schemaVersion: '1.0';
  generators: NewWorkspaceGenerator[];
  suggestedWorkspaceFoldersRoot: string;
}

export type AssetProjectionCategory =
  | 'STRUCTURE'
  | 'MODEL'
  | 'TEXTURE'
  | 'ANIMATION'
  | 'LANGUAGE'
  | 'SOUND'
  | 'RESOURCE_PACK'
  | 'BLOCKSTATE'
  | 'OTHER';

export interface AssetProjectionAsset {
  sourceAvailable?: boolean;
  id: string;
  relativePath: string;
  category: AssetProjectionCategory;
  /** For textures: the folder under textures/ (block, item, entity, gui, ...), or other. */
  usage?: string;
  size: number;
  sha256: string;
  mediaType: string;
  updatedAt?: string;
  health: AssetProjectionHealthEntry;
}

export interface AssetProjectionHealthEntry {
  assetId: string;
  relativePath: string;
  status: 'READY' | 'WARNING' | 'ERROR';
  usageAssessed: boolean;
  unused: boolean;
  inboundCount: number;
  outboundCount: number;
  workspaceReferenceCount: number;
  cleanupAssessed: boolean;
  safeUnused: boolean;
  duplicateContent: boolean;
  duplicatePaths: string[];
  issueCodes: string[];
}

export interface AssetProjectionHealthSummary {
  totalAssets: number;
  readyAssets: number;
  warningAssets: number;
  errorAssets: number;
  unusedAssets: number;
  safeUnusedAssets: number;
  duplicateAssets: number;
  duplicateGroups: number;
  missingReferences: number;
  invalidDocuments: number;
  pathEscapes: number;
}

export interface AssetProjectionReference {
  sourceAssetId: string;
  sourcePath: string;
  sourcePointer: string;
  rawValue: string;
  expectedPrefix: string | null;
  targetPath: string;
  targetAssetId: string | null;
  resolution?: 'workspace_resolved' | 'vanilla_resolved' | 'dependency_resolved' | 'missing' | 'unverified' | 'invalid';
  resourceSource?: string | null;
  resourceVersion?: string | null;
  kind: 'RESOURCE_ID' | 'JSON_STRING' | 'FILE_PATH';
}

export interface AssetProjection {
  schemaVersion: '1.0';
  assets: AssetProjectionAsset[];
  references: AssetProjectionReference[];
  diagnostics: Diagnostic[];
  health: AssetProjectionHealthSummary;
}

export interface AssetImportPreview {
  sourceFileName: string;
  sourceSize: number;
  sourceSha256: string;
  sourceMediaType: string;
  category: AssetProjectionCategory;
  targetRelativePath: string;
  conflict: 'CREATE' | 'IDENTICAL' | 'REPLACE';
  targetSha256: string | null;
  duplicatePaths: string[];
  canApply: boolean;
  issueCodes: string[];
  planToken: string;
  expiresAt: string;
  requiresReplacementConfirmation: boolean;
}

export type AssetImportBatchItemPreview = Omit<
  AssetImportPreview,
  'planToken' | 'expiresAt' | 'requiresReplacementConfirmation'
>;

export interface AssetImportBatchPreview {
  items: AssetImportBatchItemPreview[];
  createCount: number;
  replaceCount: number;
  identicalCount: number;
  changedCount: number;
  canApply: boolean;
  issueCodes: string[];
  planToken: string;
  expiresAt: string;
  requiresReplacementConfirmation: boolean;
}

export type MigrationDisposition = 'supported' | 'substitute' | 'lost' | 'blocked' | 'manual';

export interface MigrationItem {
  path: string;
  name: string;
  type: string;
  disposition: MigrationDisposition;
  reasonCode: string;
  nextStep: string;
}

export interface MigrationReport {
  kind: 'loader' | 'upstream_import' | string;
  sourceGeneratorId: string;
  targetGeneratorId: string;
  sourceHash: string;
  targetDirectory: string | null;
  sourceUnchanged: boolean;
  complete: boolean;
  items: MigrationItem[];
  blockedCount: number;
  lostCount: number;
  manualCount: number;
  semanticComparison: MigrationSemanticComparison | null;
}

export interface MigrationSemanticChange {
  path: string;
  name: string;
  type: string;
  change: 'changed' | 'unexpected' | 'added' | 'removed' | string;
}

export interface MigrationSemanticComparison {
  generatorChanged: boolean;
  workspaceMetadataPreserved: boolean;
  preservedElementCount: number;
  changedElementCount: number;
  addedElementCount: number;
  removedElementCount: number;
  changes: MigrationSemanticChange[];
}

export type LoaderMigrationPreview = MigrationReport;
export type UpstreamImportPreview = MigrationReport;

export interface PublishBatch {
  id: UUID;
  name: string;
  sourceDirectory: string;
  outputPath: string;
  sha256: string;
  assetCount: number;
  createdAt: Timestamp;
  assets: string[];
}

export interface PublishBatchListProjection {
  items: PublishBatch[];
  total?: number;
  pageSize?: number;
  nextCursor?: string | null;
}

export interface ClientLoadPreparation {
  zipRelativePath: string;
  sha256: string;
  packFormat: number;
  optionsRelativePath: string;
  readyForClient: boolean;
  clientLaunched: boolean;
  complete: boolean;
}

export type CopyResultPayload = MigrationReport;

export interface PublishBatchResultPayload {
  complete: boolean;
  batch: PublishBatch;
}

export interface Query<T = unknown> {
  messageType: 'query';
  schemaVersion: '1.0' | '1.1';
  requestId: UUID;
  workspaceId: UUID;
  operation: QueryOperation;
  payload?: T;
}

export interface QueryResult<T = unknown> {
  messageType: 'query_result';
  schemaVersion: '1.0' | '1.1';
  requestId: UUID;
  workspaceId: UUID;
  operation: QueryOperation;
  status: 'succeeded' | 'rejected' | 'failed';
  revision: Revision;
  data: T;
  diagnostics: Diagnostic[];
}

/* =========================================================================
 * Events
 * ========================================================================= */

export type EventType =
  | 'workspace_revision_advanced'
  | 'mod_element_created'
  | 'mod_element_updated'
  | 'mod_element_deleted'
  | 'procedure_updated'
  | 'registry_updated'
	| 'datagen_published'
  | 'diagnostics_changed'
  | 'task_started'
  | 'task_progressed'
  | 'task_log_appended'
  | 'task_completed'
  | 'connectivity_changed'
  | 'capabilities_changed'
  | 'bridge_recovery_required'
  | 'recovery_point_created'
  | 'workspace_restored'
  | 'workspace_created'
  | 'workspace_plan_applied'
  | 'loader_migration_executed'
  | 'upstream_workspace_imported'
  | 'publish_batch_created'
  | 'resource_pack_client_prepared'
  | 'asset_imported'
  | 'assets_imported'
  | 'asset_moved'
  | 'asset_deleted'
  | 'asset_external_edit_committed';

export interface BaseEvent<E extends EventType, P> {
  messageType: 'event';
  schemaVersion: '1.0';
  eventId: UUID;
  workspaceId: UUID;
  revision: Revision;
  sequence: number;
  occurredAt: Timestamp;
  event: E;
  causedByRequestId: UUID | null;
  payload: P;
}

export type RevisionAdvancedEvent = BaseEvent<
  'workspace_revision_advanced',
  {
    changedPaths: string[];
    actor: 'ui' | 'mcp' | 'headless' | 'legacy_ui' | 'system';
  }
>;

export type WorkspacePlanAppliedEvent = BaseEvent<
  'workspace_plan_applied',
  {
    planId: string;
    idempotencyKey: string;
    operationCount: number;
    targetDigest: string;
    idempotentReplay: false;
    semanticDiff: Record<string, unknown>[];
    changedPaths: string[];
  }
>;

export type ModElementCreatedEvent = BaseEvent<
  'mod_element_created',
  {
    element: ModElementSummary;
  }
>;

export type ModElementUpdatedEvent = BaseEvent<
  'mod_element_updated',
  {
    element: ModElementSummary;
  }
>;

export type ProcedureUpdatedEvent = BaseEvent<
  'procedure_updated',
  {
    element: ModElementSummary;
  }
>;

export type RegistryUpdatedEvent = BaseEvent<
  'registry_updated',
  Record<string, unknown>
>;

export type DatagenPublishedEvent = BaseEvent<
  'datagen_published',
  DatagenPreview
>;

export type ModElementDeletedEvent = BaseEvent<
  'mod_element_deleted',
  {
    elementId: UUID;
    name: string;
  }
>;

export type DiagnosticsChangedEvent = BaseEvent<
  'diagnostics_changed',
  {
    counts: DiagnosticCounts;
    diagnostics: Diagnostic[];
  }
>;

export type TaskEvent = BaseEvent<
  'task_started' | 'task_progressed' | 'task_completed',
  {
    task: TaskSummary;
  }
>;

export type TaskLogAppendedEvent = BaseEvent<
  'task_log_appended',
  {
    taskId: UUID;
    entries: TaskLogEntry[];
  }
>;

export type ConnectivityChangedEvent = BaseEvent<
  'connectivity_changed',
  ConnectionProjection
>;

export type CapabilitiesChangedEvent = BaseEvent<
  'capabilities_changed',
  {
    capabilities: CapabilityDecision[];
  }
>;

export type BridgeRecoveryRequiredEvent = BaseEvent<
  'bridge_recovery_required',
  {
    reasonCode: string;
    lastCommittedRevision: Revision;
    uncommittedRequestIds: UUID[];
  }
>;

export type RecoveryPointCreatedEvent = BaseEvent<
  'recovery_point_created',
  {
    recoveryPoint: RecoveryPoint;
  }
>;

export type WorkspaceRestoredEvent = BaseEvent<
  'workspace_restored',
  {
    recoveryPointId: string;
    actor: RecoveryPointActor;
    changedPaths: string[];
  }
>;

export type WorkspaceCreatedEvent = BaseEvent<
  'workspace_created',
  {
    workspaceFile: string;
    generatorId: string;
    modId: string;
  }
>;

export type LoaderMigrationExecutedEvent = BaseEvent<
  'loader_migration_executed',
  CopyResultPayload
>;

export type UpstreamWorkspaceImportedEvent = BaseEvent<
  'upstream_workspace_imported',
  CopyResultPayload
>;

export type PublishBatchCreatedEvent = BaseEvent<
  'publish_batch_created',
  PublishBatchResultPayload
>;

export type ResourcePackClientPreparedEvent = BaseEvent<
  'resource_pack_client_prepared',
  ClientLoadPreparation
>;

export type AssetImportedEvent = BaseEvent<
  'asset_imported',
  CommandResultData
>;

export type AssetsImportedEvent = BaseEvent<
  'assets_imported',
  CommandResultData
>;

export type AssetMovedEvent = BaseEvent<
  'asset_moved',
  CommandResultData
>;

export type AssetDeletedEvent = BaseEvent<
  'asset_deleted',
  CommandResultData
>;

export type AssetExternalEditCommittedEvent = BaseEvent<
  'asset_external_edit_committed',
  {
    assetId: string;
    relativePath: string;
    openedSha256: string;
    currentSha256: string;
    recoveryPointId: string;
    asset: AssetProjectionAsset;
    health: AssetProjectionHealthSummary;
  }
>;

export type CoreEvent =
  | RevisionAdvancedEvent
  | ModElementCreatedEvent
  | ModElementUpdatedEvent
  | ProcedureUpdatedEvent
  | RegistryUpdatedEvent
	| DatagenPublishedEvent
  | ModElementDeletedEvent
  | DiagnosticsChangedEvent
  | TaskEvent
  | TaskLogAppendedEvent
  | ConnectivityChangedEvent
  | CapabilitiesChangedEvent
  | BridgeRecoveryRequiredEvent
  | RecoveryPointCreatedEvent
  | WorkspaceRestoredEvent
  | WorkspaceCreatedEvent
  | WorkspacePlanAppliedEvent
  | LoaderMigrationExecutedEvent
  | UpstreamWorkspaceImportedEvent
  | PublishBatchCreatedEvent
  | ResourcePackClientPreparedEvent
  | AssetImportedEvent
  | AssetsImportedEvent
  | AssetMovedEvent
  | AssetDeletedEvent
  | AssetExternalEditCommittedEvent;

/* =========================================================================
 * Scenario Schema
 * ========================================================================= */

export interface ScenarioTimelineEntry {
  afterMs: number;
  message: CoreEvent | CommandResult | QueryResult;
}

export interface ScenarioExpectedUi {
  announcement: string | null;
  primaryAction: string | null;
  focusTarget: string | null;
}

export interface ScenarioDefinition {
  schemaVersion: '1.0';
  scenarioId: string;
  extendsScenarioId?: string | null;
  title: LocalizedText;
  description: string;
  viewportState:
    | 'ready'
    | 'empty'
    | 'loading'
    | 'error'
    | 'offline'
    | 'conflict'
    | 'permission_denied'
    | 'degraded'
    | 'recovery';
  initialMessages: (QueryResult | CoreEvent | CommandResult)[];
  timeline?: ScenarioTimelineEntry[];
  expectedUi: ScenarioExpectedUi;
}

/** Separately negotiated contract; these fields never extend frozen v1.0 objects. */
export interface AcceptanceCoverageDiagnostics {
  schemaVersion: '1';
  taskId: UUID;
  state: 'running' | 'report_unavailable' | 'business_failed' | 'no_business' | 'duplicate'
    | 'required_cases_missing' | 'insufficient' | 'passed_current_input' | 'passed_historical_input';
  reasonCode: string;
  evidenceScope: 'required_cases' | 'minimum_only_legacy';
  inputScope: 'unverified' | 'current_at_completion' | 'current_at_export' | 'historical_at_export';
  required: number | null;
  minimumTests: number | null;
  uniqueExecuted: number | null;
  shortfall: number | null;
  duplicates: { className: string; name: string }[];
  missingCases: { className: string; name: string }[];
}

export interface RequiredCaseManifest {
  schemaVersion: '1';
  id: string;
  identityKind: 'junit_tuple' | 'gametest_resource';
  minimumTests: number;
  cases: { className: string; name: string }[];
  sha256: string;
}

export interface PreviewAcceptanceResult {
  contract: 'required_cases';
  schemaVersion: '1';
  selectedVersion?: string;
  requestId: string;
  status: string;
  diagnostics?: Diagnostic[];
  manifests?: RequiredCaseManifest[];
  core?: CommandResult | QueryResult;
}

export interface PreviewRequest {
  supportedVersions: string[];
  operation: 'negotiate' | 'catalog' | 'opt_in' | 'revoke' | 'command' | 'acceptance';
  generatorId?: string;
  workspaceFolderPath?: string;
  expectedRevision?: number;
  command?: string;
  payload?: Record<string, unknown>;
}
export interface PreviewTarget {
  generatorId: string;
  loader: LoaderType;
  minecraftVersion: string;
  trackId: TrackId | 'advanced';
  previewRequired: boolean;
  selected: boolean;
  destination: string;
  available: boolean;
  workspaceGeneratorName: string;
  capabilities: {
    supportStage?: 'registered' | 'native_preview' | 'scoped_support';
    environmentQualified?: boolean;
    environmentEvidence?: string;
    operations?: { operation: string; ready: boolean; reasonCode: string; evidence: string; available: boolean; accessReasonCode: string }[];
    elementTypes?: { elementType: string; supported: boolean; reasonCode: string; fields: string[] }[];
  };
}
export interface PreviewResult {
  contract: 'preview_targets';
  schemaVersion: '1';
  requestId: string;
  workspaceId: string;
  selectedVersion?: string;
  status: string;
  revision?: number;
  diagnostics: Diagnostic[];
  targets?: PreviewTarget[];
  core?: CommandResult;
  acceptance?: PreviewAcceptanceResult;
}

/** Separate extension; the frozen UI-Core 1.0 envelope is unchanged. */
export interface VersionCopyUpgradeEntry {
  path: string; sourceValue: unknown; disposition: 'convertible' | 'manual' | 'unsupported';
  reasonCode: string; targetMeaning: string; recovery: string; evidence: string;
}
export interface VersionCopyUpgradePlan {
  planId: string; ruleVersion: string; sourceWorkspaceId: string; sourceRevision: number;
  sourceGeneratorId: string; targetGeneratorId: string; sourceFingerprint: string;
  copyOnly: boolean; executionAvailable: boolean; sourceUnchanged: boolean;
  worldPolicy: string; recovery: string; entries: VersionCopyUpgradeEntry[];
  counts: { convertible: number; manual: number; unsupported: number };
  outputName?: string; targetDirectory?: string; targetPluginFingerprint?: string;
}
export interface VersionCopyUpgradeResult {
  contract: 'version_copy_upgrade'; schemaVersion: '1' | '2'; selectedVersion?: '1' | '2'; requestId: string;
  workspaceId: string; status: 'succeeded' | 'rejected' | 'failed'; revision?: number; executionAvailable?: boolean;
  plan?: VersionCopyUpgradePlan; diagnostics: { code: string; message: string }[];
  execution?: { status: 'prepared' | 'failed'; conversionComplete: boolean; targetDirectory: string;
    targetWorkspaceFile?: string; sourceUnchanged?: boolean; acceptance: 'not_run'; worldsCopied: false; detail?: string };
}
export interface VersionCopyUpgradeV2Request {
  operation: 'preview' | 'execute'; targetGeneratorId: string; outputName: string;
  planId?: string; expectedRevision?: number; userApproved?: boolean;
}
