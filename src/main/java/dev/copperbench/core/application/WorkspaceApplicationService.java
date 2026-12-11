package dev.copperbench.core.application;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.copperbench.core.contract.UiCore;
import dev.copperbench.core.contract.UiCore.ActionHint;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.CommandOutcome;
import dev.copperbench.core.contract.UiCore.CommandResult;
import dev.copperbench.core.contract.UiCore.Diagnostic;
import dev.copperbench.core.contract.UiCore.Event;
import dev.copperbench.core.contract.UiCore.LocalizedText;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.contract.UiCore.PermissionProfile;
import dev.copperbench.core.contract.UiCore.Query;
import dev.copperbench.core.contract.UiCore.QueryResult;
import dev.copperbench.core.contract.UiCore.RequestContext;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore.Decision;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore.TransactionResult;
import dev.copperbench.core.workspace.WorkspaceCreationService;
import dev.copperbench.automation.security.TaskAuthorizationStore;
import dev.copperbench.assets.AssetPublishBatchService;
import dev.copperbench.assets.AssetImportBatchPlan;
import dev.copperbench.assets.AssetImportBatchService;
import dev.copperbench.assets.AssetImportPlan;
import dev.copperbench.assets.AssetImportService;
import dev.copperbench.assets.AssetImportService.AssetImportException;
import dev.copperbench.assets.AssetMovePlan;
import dev.copperbench.assets.AssetMoveService;
import dev.copperbench.assets.AssetMoveService.AssetMoveException;
import dev.copperbench.assets.AssetDescriptor;
import dev.copperbench.assets.AssetHealthReport;
import dev.copperbench.assets.AssetPathViolationException;
import dev.copperbench.assets.AssetReferenceGraph;
import dev.copperbench.assets.AssetWorkspaceService;
import dev.copperbench.assets.BlockbenchBridgeException;
import dev.copperbench.assets.BlockbenchProcessService;
import dev.copperbench.assets.ResourcePackClientLoadService;
import dev.copperbench.assets.ResourcePackExportService;
import dev.copperbench.core.workspace.WorkspaceState;
import dev.copperbench.core.workspace.project.GradleProjectOperations;
import dev.copperbench.core.workspace.WorkspaceState.Element;
import dev.copperbench.history.LocalHistoryException;
import dev.copperbench.history.LocalHistoryService;
import dev.copperbench.history.RecoveryPoint;
import dev.copperbench.history.RecoveryPointRequest;
import dev.copperbench.history.RecoveryPointSource;
import dev.copperbench.history.RestoreResult;
import dev.copperbench.history.WorkspaceChange;
import dev.copperbench.migration.LoaderMigrationRebuildService;
import dev.copperbench.migration.LoaderMigrationService;
import dev.copperbench.migration.MigrationReport;
import dev.copperbench.migration.MigrationReport.Disposition;
import dev.copperbench.migration.MigrationReport.MigrationItem;
import dev.copperbench.migration.UpstreamWorkspaceImportService;
import dev.copperbench.core.plugin.InstalledPluginInventoryService;
import dev.copperbench.release.ElementCoverageCatalog;
import dev.copperbench.release.ReleaseManifest;
import dev.copperbench.release.UpstreamToolCatalog;
import dev.copperbench.procedure.ProcedureIr;
import dev.copperbench.procedure.ProcedureIrCodec;
import dev.copperbench.references.WorkspaceReferenceIndex;
import dev.copperbench.tracks.VersionTrackCatalog;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.MarkerManager;
import net.mcreator.element.types.Biome;
import net.mcreator.element.types.Dimension;
import net.mcreator.element.types.interfaces.LimitedOptions;
import net.mcreator.element.types.interfaces.Numeric;
import net.mcreator.element.types.interfaces.NonNullIf;
import net.mcreator.workspace.references.ModElementReference;
import net.mcreator.workspace.references.TextureReference;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import static dev.copperbench.core.application.AssetProjectionService.asset;

/** Shared command/query service for legacy UI, JCEF, MCP and headless adapters. */
public final class WorkspaceApplicationService {

	private static final Gson GSON = new Gson();
	private static final Logger LOG = LogManager.getLogger(WorkspaceApplicationService.class);
	private static final Marker OPERATION_FAILURE = MarkerManager.getMarker("COPPERBENCH_OPERATION_FAILURE");
	private static final Pattern ELEMENT_NAME = ElementMappingSupport.ELEMENT_NAME;
	private static final Pattern VARIABLE_NAME = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");
	private static final Pattern RESOURCE_PATH = Pattern.compile("^[a-z0-9_./-]+$");
	private static final Pattern LANGUAGE_KEY = Pattern.compile("^[a-z0-9_.-]+$");
	private static final Set<String> REGISTRY_NAMES = Set.of("variables", "tags", "languageKeys", "sounds");
	/** Sound events: dotted lowercase names, sound files named relative to sounds/ without .ogg, vanilla sound sources. */
	private static final Pattern SOUND_NAME = Pattern.compile("^[a-z0-9_.-]+$");
	private static final Pattern SOUND_FILE = Pattern.compile("^[a-z0-9_./-]+$");
	private static final Set<String> SOUND_CATEGORIES = Set.of("master", "music", "record", "weather", "block", "hostile",
			"neutral", "player", "ambient", "voice");
	private static final Set<String> ELEMENT_TYPES = Set.copyOf(ElementCoverageCatalog.FIRST_PARTY_SLICE);
	private static final int TASK_EVENT_HISTORY_LIMIT = 2048;
	private static final ProcedureIrCodec PROCEDURES = new ProcedureIrCodec();

	private final RevisionedWorkspaceStore store;
	private final WorkspaceTaskGateway tasks;
	private final WorkspaceMutationGateway mutations;
	private final LocalHistoryService history;
	private final WorkspaceStateReloader reloader;
	private final VersionTrackCatalog tracks;
	private final PreviewAccess previews;
	private final LoaderMigrationService migrations;
	private final LoaderMigrationRebuildService rebuilds;
	private final UpstreamWorkspaceImportService imports;
	private final Function<UUID, Path> workspaceRoots;
	private final Clock clock;
	private final Supplier<UUID> ids;
	private final InstalledPluginInventoryService installedPlugins;
	private final WorkspaceCreationService workspaceCreation;
	private final WorkspacePlanEngine plans;
	private final LocalWorkspaceTemplateService localTemplates;
	private final TaskAuthorizationStore taskAuthorizations;
	private final WorkspaceReferenceIndex references = new WorkspaceReferenceIndex();
	private final AssetProjectionService assetProjections = new AssetProjectionService(references);
	private final Map<UUID, WorkspaceEventStream> eventStreams = new ConcurrentHashMap<>();
	private final Map<String, AssetImportSourceGrant> assetImportSourceGrants = new ConcurrentHashMap<>();
	private final Map<String, ModelingImportGrant> modelingImportGrants = new ConcurrentHashMap<>();
	private record ModelingImportGrant(UUID workspaceId, dev.copperbench.assets.BlockbenchImportService.Plan plan, Instant expiresAt) {}
	private final Map<String, AssetImportPlanGrant> assetImportPlanGrants = new ConcurrentHashMap<>();
	private final Map<String, AssetImportBatchPlanGrant> assetImportBatchPlanGrants = new ConcurrentHashMap<>();
	private final Map<String, AssetMovePlanGrant> assetMovePlanGrants = new ConcurrentHashMap<>();
	private final Map<String, AssetDeletePlanGrant> assetDeletePlanGrants = new ConcurrentHashMap<>();
	private static final Duration ASSET_IMPORT_GRANT_TTL = Duration.ofMinutes(10);
	private static final Duration ASSET_MOVE_PLAN_TTL = Duration.ofMinutes(10);

	public WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks, Clock clock,
			Supplier<UUID> ids) {
		this(store, tasks, WorkspaceMutationGateway.noOp(), clock, ids);
	}

	private JsonObject workspaceHealth(Query query, WorkspaceState state) {
		JsonObject projection = new JsonObject();
		projection.addProperty("revision", state.revision());
		projection.add("elements", elementCounts(state.elements()));

		JsonObject referenceProjection = references.projection(state, "");
		JsonObject referenceHealth = new JsonObject();
		JsonObject referenceStats = referenceProjection.getAsJsonObject("stats");
		JsonArray referenceDiagnostics = referenceProjection.getAsJsonArray("diagnostics");
		referenceHealth.addProperty("edgeCount", referenceStats.get("edgeCount").getAsInt());
		referenceHealth.addProperty("danglingCount", referenceDiagnostics.size());
		referenceHealth.add("diagnostics", referenceDiagnostics.deepCopy());
		projection.add("references", referenceHealth);

		JsonObject assetHealth = new JsonObject();
		List<Diagnostic> assetDiagnostics = List.of();
		String assetSnapshot = "unavailable";
		Path root = workspaceRoot(query.workspaceId());
		if (root == null) {
			assetHealth.addProperty("indexed", false);
			assetHealth.addProperty("reasonCode", "ASSET_WORKSPACE_ROOT_UNAVAILABLE");
		} else {
			try {
				AssetProjectionService.Observation observation = assetProjections.read(root, state);
				AssetHealthReport health = observation.health();
				assetDiagnostics = observation.diagnostics();
				assetSnapshot = observation.snapshot();
				assetHealth.addProperty("indexed", true);
				assetHealth.add("summary", GSON.toJsonTree(health.summary()));
				assetHealth.add("diagnostics", GSON.toJsonTree(assetDiagnostics));
			} catch (RuntimeException exception) {
				assetHealth.addProperty("indexed", false);
				assetHealth.addProperty("reasonCode", "ASSET_QUERY_FAILED");
			}
		}
		projection.add("assets", assetHealth);
		JsonObject diagnosticSummary = workspaceDiagnosticCounts(state, referenceDiagnostics, assetDiagnostics);
		diagnosticSummary.addProperty("scope", "workspace_current");
		boolean unverifiedAssets = assetDiagnostics.stream().anyMatch(diagnostic -> diagnostic.code().equals("EXTERNAL_ASSET_REFERENCE_UNVERIFIED")
				|| diagnostic.code().equals("EXTERNAL_ASSET_REFERENCE"));
		diagnosticSummary.addProperty("collectionState", assetHealth.get("indexed").getAsBoolean() && !unverifiedAssets ? "complete" : "partial");
		diagnosticSummary.addProperty("snapshotId", UUID.nameUUIDFromBytes((state.revision() + "\n" + assetSnapshot + "\n" + diagnosticSummary)
				.getBytes(StandardCharsets.UTF_8)).toString());
		projection.add("diagnostics", diagnosticSummary);

		JsonObject generatorHealth = new JsonObject();
		JsonObject generator = state.generator();
		String generatorId = generator.has("id") && generator.get("id").isJsonPrimitive()
				? generator.get("id").getAsString() : "";
		var decision = tracks.decision(generatorId);
		generatorHealth.add("generator", generator.deepCopy());
		generatorHealth.addProperty("status", decision.status().name().toLowerCase(Locale.ROOT));
		generatorHealth.addProperty("reasonCode", decision.reasonCode());
		generatorHealth.addProperty("generatable", decision.generatable());
		projection.add("generator", generatorHealth);

		JsonObject risk = new JsonObject();
		JsonObject migrationRisk = new JsonObject();
		JsonArray migrationTargets = new JsonArray();
		for (var track : tracks.tracks()) {
			for (var loader : track.loaders()) {
				if (tracks.migratable(generatorId, loader.generatorId())) migrationTargets.add(loader.generatorId());
			}
		}
		migrationRisk.addProperty("requiresUserApproval", true);
		migrationRisk.addProperty("copyOnly", true);
		migrationRisk.add("availableTargetGeneratorIds", migrationTargets);
		migrationRisk.addProperty("availableTargetCount", migrationTargets.size());
		risk.add("loaderMigration", migrationRisk);
		JsonObject aiBatchRisk = new JsonObject();
		aiBatchRisk.addProperty("reviewModel", "workspace_plan");
		aiBatchRisk.addProperty("maxOperations", WorkspacePlanEngine.maxOperations());
		aiBatchRisk.addProperty("highImpactOperationThreshold", WorkspacePlanEngine.highImpactOperationThreshold());
		aiBatchRisk.addProperty("highImpactObjectThreshold", WorkspacePlanEngine.highImpactObjectThreshold());
		risk.add("aiBatchChanges", aiBatchRisk);
		projection.add("risk", risk);

		JsonObject taskHealth = new JsonObject();
		taskHealth.addProperty("activeCount", tasks.active(query.workspaceId()).size());
		taskHealth.addProperty("recentFailureScope", "current_session");
		taskHealth.add("recentFailed", recentFailedTasks(query.workspaceId()));
		projection.add("tasks", taskHealth);

		JsonObject recoveryHealth = new JsonObject();
		if (history == null) {
			recoveryHealth.addProperty("available", false);
			recoveryHealth.addProperty("reasonCode", "LOCAL_HISTORY_UNAVAILABLE");
			recoveryHealth.addProperty("recoveryPointCount", 0);
			recoveryHealth.add("currentRecoveryPointId", JsonNull.INSTANCE);
			recoveryHealth.addProperty("currentStateMatchesRecoveryPoint", false);
		} else {
			try {
				List<RecoveryPoint> recoveryPoints = history.listRecoveryPoints();
				String currentRecoveryPointId = history.currentRecoveryPointId();
				recoveryHealth.addProperty("available", true);
				recoveryHealth.addProperty("recoveryPointCount", recoveryPoints.size());
				if (currentRecoveryPointId == null) recoveryHealth.add("currentRecoveryPointId", JsonNull.INSTANCE);
				else recoveryHealth.addProperty("currentRecoveryPointId", currentRecoveryPointId);
				recoveryHealth.addProperty("currentStateMatchesRecoveryPoint", currentRecoveryPointId != null);
			} catch (LocalHistoryException exception) {
				recoveryHealth.addProperty("available", false);
				recoveryHealth.addProperty("reasonCode", "HISTORY_READ_FAILED");
				recoveryHealth.addProperty("recoveryPointCount", 0);
				recoveryHealth.add("currentRecoveryPointId", JsonNull.INSTANCE);
				recoveryHealth.addProperty("currentStateMatchesRecoveryPoint", false);
			}
		}
		projection.add("recovery", recoveryHealth);
		return projection;
	}

	private JsonObject sourceManagementProjection(Element element, RequestContext context) {
		boolean writable = context.permission() != PermissionProfile.READ_ONLY;
		boolean code = element.type().equals("code");
		JsonObject source = new JsonObject();
		source.addProperty("mode", element.ownership());
		source.addProperty("generated", element.ownership().equals("generated"));
		source.addProperty("manual", element.ownership().equals("manual"));
		source.addProperty("canTakeOver", writable && element.ownership().equals("generated"));
		source.addProperty("canReattach", writable && !code && element.ownership().equals("manual"));
		source.addProperty("reattachRequiresApproval", !code);
		source.addProperty("operation", "set_mod_element_source_management");
		return source;
	}

	private JsonObject workspaceDiagnosticCounts(WorkspaceState state, JsonArray referenceDiagnostics,
			List<Diagnostic> assetDiagnostics) {
		Map<String, Diagnostic> unique = new LinkedHashMap<>();
		for (Element element : state.elements()) {
			Diagnostic diagnostic = validateElementValues(element.id(), element.type(), element.values());
			if (diagnostic != null) unique.put(GSON.toJson(diagnostic), diagnostic);
			if (diagnostic == null && element.type().equals("procedure") && !element.ownership().equals("manual")) {
				try {
					var ir = PROCEDURES.read(BlockFieldContract.merged(element.values()), element.id());
					for (Diagnostic procedureIssue : procedureDiagnostics(element.id(), procedureIssues(ir)))
						unique.put(GSON.toJson(procedureIssue), procedureIssue);
				} catch (RuntimeException invalidGraph) {
					Diagnostic invalid = diagnostic("PROCEDURE_IR_INVALID", "diagnostic.procedure_ir_invalid",
							"The Procedure graph could not be parsed.", elementPath(element.id()) + "/procedureIr", element.id());
					unique.put(GSON.toJson(invalid), invalid);
				}
			}
			JsonObject configuration = mutations.elementConfiguration(element);
			if ("drift".equals(optionalString(configuration, "status"))) {
				Diagnostic drift = diagnostic("CONFIGURATION_DRIFT", "diagnostic.configuration_drift",
						"Declared configuration differs from the effective definition. Review both values before editing.",
						elementPath(element.id()), element.id());
				unique.put(GSON.toJson(drift), drift);
			}
		}
		for (JsonElement raw : referenceDiagnostics) {
			Diagnostic diagnostic = GSON.fromJson(raw, Diagnostic.class);
			unique.put(GSON.toJson(diagnostic), diagnostic);
		}
		for (Diagnostic diagnostic : assetDiagnostics) unique.put(GSON.toJson(diagnostic), diagnostic);
		JsonObject counts = new JsonObject();
		counts.addProperty("total", unique.size());
		for (UiCore.Severity severity : UiCore.Severity.values())
			counts.addProperty(severity.name().toLowerCase(Locale.ROOT), unique.values().stream().filter(d -> d.severity() == severity).count());
		counts.add("items", GSON.toJsonTree(unique.values()));
		return counts;
	}

	private JsonArray recentFailedTasks(UUID workspaceId) {
		JsonArray failed = new JsonArray();
		WorkspaceEventStream retained = eventStreams.get(workspaceId);
		if (retained == null) return failed;
		Set<String> seenTaskIds = new HashSet<>();
			for (Event event : retained.history().reversed()) {
				if (failed.size() >= 5) break;
				if (!"task_completed".equals(event.event()) || !event.payload().has("task")) continue;
				JsonObject task = event.payload().getAsJsonObject("task");
				if (!task.has("state") || !"failed".equals(task.get("state").getAsString())) continue;
				String taskId = task.has("id") ? task.get("id").getAsString() : "";
				if (!taskId.isBlank() && !seenTaskIds.add(taskId)) continue;
				JsonObject item = task.deepCopy();
				item.addProperty("observedAt", event.occurredAt());
				failed.add(item);
			}
		return failed;
	}

	/** Grants a bounded multi-selection without exposing any external absolute path to browser code. */
	public List<AssetImportSelectionGrant> grantAssetImportSources(List<Path> sources) {
		Objects.requireNonNull(sources, "sources");
		if (sources.isEmpty()) return List.of();
		if (sources.size() > 64)
			throw new AssetImportException("ASSET_IMPORT_BATCH_TOO_LARGE", "At most 64 assets can be imported at once");
		List<Path> validated = new ArrayList<>(sources.size());
		try {
			for (Path source : sources) {
				Path real = Objects.requireNonNull(source, "source").toRealPath();
				if (!Files.isRegularFile(real))
					throw new AssetImportException("ASSET_IMPORT_SOURCE_UNAVAILABLE",
							"Selected import source is not a file");
				validated.add(real);
			}
		} catch (AssetImportException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new AssetImportException("ASSET_IMPORT_SOURCE_UNAVAILABLE",
					"One of the selected import sources is unavailable", exception);
		}
		return validated.stream().map(this::grantAssetImportSource).toList();
	}

	private CommandOutcome importAssetBatch(Command command, RequestContext context) {
		if (history == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_IMPORT_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_import_recovery_unavailable",
					"Asset import requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(command.workspaceId());
		if (root == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset import.", null, null));
		AssetImportBatchPlanGrant approved;
		boolean confirmReplace;
		try {
			approved = assetImportBatchPlanGrant(requiredString(command.payload(), "planToken"), command.workspaceId());
			confirmReplace = command.payload().has("confirmReplace") && command.payload().get("confirmReplace").isJsonPrimitive()
					&& command.payload().getAsJsonPrimitive("confirmReplace").isBoolean()
					&& command.payload().getAsJsonPrimitive("confirmReplace").getAsBoolean();
		} catch (AssetImportException exception) {
			return failed(command, currentRevision(command.workspaceId()), diagnostic(exception.code(),
					"diagnostic.asset_import_failed", exception.getMessage(), null, null));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		if (approved.plan().replaceCount() > 0 && !confirmReplace)
			return failed(command, currentRevision(command.workspaceId()), diagnostic(
					"ASSET_IMPORT_REPLACE_CONFIRMATION_REQUIRED", "diagnostic.asset_import_replace_confirmation_required",
					"Replacing existing assets in a batch requires explicit confirmation after preview.",
					"/confirmReplace", null));
		if (!approved.plan().canApply())
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_IMPORT_BATCH_NOT_APPLICABLE",
					"diagnostic.asset_import_failed", "The reviewed asset import batch is blocked or has no changes.",
					"/planToken", null));

		AssetImportBatchService importer = new AssetImportBatchService(new AssetWorkspaceService(root), history);
		TransactionResult<AssetImportBatchMutation> transaction = store.transact(command.workspaceId(),
				command.expectedRevision(), state -> {
			try {
				AssetImportBatchService.ApplyResult applied = importer.apply(approved.plan(), context.actor(),
						command.payload().has("clientMutationId") ? command.payload().get("clientMutationId").getAsString()
								: command.requestId().toString());
				Diagnostic revisionFailure = persistAssetRevision(state, command, applied.recoveryPoint());
				if (revisionFailure != null) return Decision.abort(AssetImportBatchMutation.rejected(revisionFailure));
				return Decision.commit(AssetImportBatchMutation.success(applied, state.nextEventSequence()),
						applied.assets().stream().map(asset -> "/" + asset.relativePath()).toList());
			} catch (AssetImportException exception) {
				return Decision.abort(AssetImportBatchMutation.rejected(diagnostic(exception.code(),
						"diagnostic.asset_import_failed", exception.getMessage(), null, null)));
			} catch (LocalHistoryException exception) {
				return Decision.abort(AssetImportBatchMutation.rejected(failureDiagnostic(command,
						"RECOVERY_POINT_FAILED", "diagnostic.recovery_point_failed",
						"The required recovery point could not be created; the workspace was not changed.",
						null, null, exception)));
			}
		});
		CommandOutcome conflict = checkFailure(command, transaction);
		if (conflict != null) return conflict;
		AssetImportBatchMutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());

		assetImportBatchPlanGrants.remove(approved.id());
		approved.sourceGrantIds().forEach(assetImportSourceGrants::remove);
		AssetReferenceGraph refreshed = assetProjections.scan(root);
		AssetHealthReport refreshedHealth = assetProjections.health(refreshed,
				store.read(command.workspaceId()).orElseThrow());
		JsonObject data = new JsonObject();
		data.addProperty("complete", true);
		data.addProperty("importedCount", mutation.applied().importedCount());
		data.addProperty("skippedIdenticalCount", mutation.applied().skippedIdenticalCount());
		data.addProperty("createCount", mutation.applied().createCount());
		data.addProperty("replaceCount", mutation.applied().replaceCount());
		JsonArray importedAssets = new JsonArray();
		for (AssetDescriptor imported : mutation.applied().assets())
			importedAssets.add(asset(imported, refreshedHealth.findById(imported.id()).orElseThrow()));
		data.add("assets", importedAssets);
		data.add("health", GSON.toJsonTree(refreshedHealth.summary()));
		Event event = event(command, transaction.revision(), mutation.sequence(), "assets_imported", data.deepCopy());
		return new CommandOutcome(result(command, "committed", transaction.revision(), mutation.applied().recoveryPoint(),
				JsonNull.INSTANCE, data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private QueryResult previewAssetImportBatch(Query query, WorkspaceState state) {
		if (history == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_IMPORT_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_import_recovery_unavailable",
					"Asset import requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(query.workspaceId());
		if (root == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset import.", null, null));
		try {
			JsonArray items = query.payload().has("items") && query.payload().get("items").isJsonArray()
					? query.payload().getAsJsonArray("items") : new JsonArray();
			if (items.isEmpty()) throw new IllegalArgumentException("items must not be empty");
			if (items.size() > 64) throw new IllegalArgumentException("asset import batch may contain at most 64 items");
			List<String> sourceGrantIds = new ArrayList<>(items.size());
			List<AssetImportBatchService.Request> requests = new ArrayList<>(items.size());
			for (JsonElement raw : items) {
				if (!raw.isJsonObject()) throw new IllegalArgumentException("each batch item must be an object");
				JsonObject item = raw.getAsJsonObject();
				String grantId = requiredString(item, "sourceGrantId");
				String target = requiredString(item, "targetRelativePath");
				AssetImportSourceGrant grant = assetImportSourceGrant(grantId);
				sourceGrantIds.add(grantId);
				requests.add(new AssetImportBatchService.Request(grant.source(), target));
			}
			AssetImportBatchPlan plan = new AssetImportBatchService(new AssetWorkspaceService(root), history).preview(requests);
			String planToken = ids.get().toString();
			Instant expiresAt = clock.instant().plus(ASSET_IMPORT_GRANT_TTL);
			assetImportBatchPlanGrants.put(planToken,
					new AssetImportBatchPlanGrant(planToken, query.workspaceId(), sourceGrantIds, plan, expiresAt));
			JsonObject data = plan.toJson();
			data.addProperty("planToken", planToken);
			data.addProperty("expiresAt", expiresAt.toString());
			data.addProperty("requiresReplacementConfirmation", plan.replaceCount() > 0);
			return querySuccess(query, state.revision(), data);
		} catch (AssetImportException exception) {
			return queryFailure(query, state.revision(), diagnostic(exception.code(),
					"diagnostic.asset_import_preview_failed", exception.getMessage(), null, null));
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
	}

	private QueryResult workspaceEnvironment(Query query, WorkspaceState state) {
		String detail = optionalString(query.payload(), "fieldContracts");
		if (detail != null && !detail.equals("full") && !detail.equals("summary"))
			return queryFailure(query, state.revision(), invalidPayload("fieldContracts must be full or summary"));
		try {
			JsonObject projection = new JsonObject();
			projection.addProperty("schemaVersion", UiCore.SCHEMA_VERSION);
			projection.addProperty("workspaceId", state.id().toString());
			projection.addProperty("workspaceName", state.name());
			projection.addProperty("workspaceKind", state.kind());
			projection.addProperty("revision", state.revision());
			projection.add("generator", state.generator());
			JsonObject gradleProject = gradleProject(state);
			if (gradleProject != null) projection.add("gradleProject", gradleProject);
			projection.add("versionTracks", versionTracks(state));
			// Adopted projects have no elements, so they publish no contracts instead of a generator's full set.
			JsonObject fieldContracts = gradleProject != null ? new JsonObject()
					: FieldContractProjection.environment(optionalString(state.generator(), "id"));
			if (gradleProject == null) fieldContracts.add("inputPreflight", ElementInputPreflight.capabilities());
			// Full contracts are about 180,000 characters; an agent that only needs versions and roots asks for a summary.
			boolean summary = "summary".equals(detail);
			projection.add("fieldContracts", summary ? FieldContractProjection.summary(fieldContracts) : fieldContracts);
			projection.addProperty("fieldContractDetail", summary ? "summary" : "full");
			projection.addProperty("fieldContractDiscovery", "get_mod_element_field_contract");
			projection.add("application", ApplicationBuildIdentity.inspect());
			Path root = workspaceRoot(query.workspaceId());
			if (root == null) projection.add("workspaceRoot", JsonNull.INSTANCE);
			else projection.addProperty("workspaceRoot", root.toAbsolutePath().normalize().toString());

			JsonObject execution = tasks.environment(query.workspaceId());
			projection.add("execution", execution == null ? new JsonObject() : execution.deepCopy());

			JsonObject workflow = new JsonObject();
			workflow.addProperty("nativeFilesAuthoritative", true);
			workflow.addProperty("structuredElementsOptional", true);
			workflow.addProperty("validateOperation", "validate_workspace");
			workflow.addProperty("buildOperation", "build_workspace");
			workflow.addProperty("diagnosticsOperation", "get_task");
			workflow.addProperty("healthOperation", "get_workspace_health");
			if (gradleProject == null) {
				workflow.addProperty("planOperation", "plan_workspace_changes");
				workflow.addProperty("generationPreflightOperation", "preview_generation");
			}
			projection.add("agentWorkflow", workflow);
			return querySuccess(query, state.revision(), projection);
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query,
					"WORKSPACE_ENVIRONMENT_UNAVAILABLE", "diagnostic.workspace_environment_unavailable",
					"The workspace execution environment could not be resolved.", null, null, exception));
		}
	}

	private QueryResult previewGeneration(Query query, WorkspaceState state) {
		if (!query.payload().isEmpty())
			return queryFailure(query, state.revision(), invalidPayload("preview_generation accepts an empty payload"));
		var observation = store.coordinate(state.id(), state.revision(), mutations::previewGeneration);
		if (observation.status() != RevisionedWorkspaceStore.TransactionResult.Status.COORDINATED) {
			JsonObject args = new JsonObject();
			args.addProperty("reason", "Workspace revision changed before generation preflight; query current inputs again.");
			return queryFailure(query, observation.revision(), diagnostic("GENERATION_INPUT_CHANGED",
					"diagnostic.generator_preparation_failed", "Generator preparation failed: {reason}", args, null, null));
		}
		return querySuccess(query, observation.revision(), observation.value());
	}

	private QueryResult fieldContract(Query query, WorkspaceState state) {
		try {
			Set<String> allowed = query.operation() == Operation.GET_FIELD_REFERENCE_OPTIONS
					? Set.of("elementType", "mappingSource", "search", "offset", "limit") : Set.of("elementType");
			if (!allowed.containsAll(query.payload().keySet())) throw new IllegalArgumentException("Unknown discovery parameter");
			String type = discoveryString(query.payload(), "elementType", false);
			if (!ElementFieldContract.known(type))
				return queryFailure(query, state.revision(), diagnostic("ELEMENT_TYPE_UNKNOWN",
						"diagnostic.element_type_unknown", "Unknown mod element type.", "/elementType", null));
			String generator = optionalString(state.generator(), "id");
			JsonObject result = query.operation() == Operation.GET_FIELD_REFERENCE_OPTIONS
					? ElementFieldContract.referenceOptions(type, generator, discoveryString(query.payload(), "mappingSource", false),
						query.payload().has("search") ? discoveryString(query.payload(), "search", true) : "",
						query.payload().has("offset") ? query.payload().get("offset").getAsBigDecimal().intValueExact() : 0,
						query.payload().has("limit") ? query.payload().get("limit").getAsBigDecimal().intValueExact() : 100)
					: ElementFieldContract.discover(type, generator);
			return querySuccess(query, state.revision(), result);
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
	}

	private static String discoveryString(JsonObject payload, String name, boolean emptyAllowed) {
		JsonElement value = payload.get(name);
		if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()
				|| !emptyAllowed && value.getAsString().isBlank())
			throw new IllegalArgumentException(name + " must be " + (emptyAllowed ? "a string" : "a nonempty string"));
		return value.getAsString();
	}

	private QueryResult previewRecoveryRestore(Query query, WorkspaceState state) {
		if (history == null)
			return queryFailure(query, state.revision(), historyUnavailable());
		String recoveryPointId;
		try {
			recoveryPointId = requiredString(query.payload(), "recoveryPointId");
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
		try {
			List<WorkspaceChange> changes = history.previewRestore(recoveryPointId);
			JsonObject projection = new JsonObject();
			projection.addProperty("recoveryPointId", recoveryPointId);
			projection.addProperty("baseRevision", state.revision());
			JsonArray items = new JsonArray();
			changes.forEach(change -> items.add(historyChange(change)));
			projection.add("changes", items);
			return querySuccess(query, state.revision(), projection);
		} catch (LocalHistoryException exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query, "HISTORY_RESTORE_PREVIEW_FAILED",
					"diagnostic.history_restore_preview_failed", "The restore impact could not be previewed.", null, null,
					exception));
		}
	}

	private record AssetImportBatchMutation(AssetImportBatchService.ApplyResult applied, long sequence,
			Diagnostic diagnostic) {
		private static AssetImportBatchMutation success(AssetImportBatchService.ApplyResult applied, long sequence) {
			return new AssetImportBatchMutation(applied, sequence, null);
		}

		private static AssetImportBatchMutation rejected(Diagnostic diagnostic) {
			return new AssetImportBatchMutation(null, 0, diagnostic);
		}
	}

	private record AssetMovePlanGrant(String id, UUID workspaceId, AssetMovePlan plan, Instant expiresAt) {
	}

	private record AssetMoveMutation(AssetMoveService.ApplyResult applied, long sequence, Diagnostic diagnostic) {
		private static AssetMoveMutation success(AssetMoveService.ApplyResult applied, long sequence) {
			return new AssetMoveMutation(applied, sequence, null);
		}

		private static AssetMoveMutation rejected(Diagnostic diagnostic) {
			return new AssetMoveMutation(null, 0, diagnostic);
		}
	}

	private void pruneAssetMovePlans() {
		Instant now = clock.instant();
		assetMovePlanGrants.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
	}

	private AssetMovePlanGrant assetMovePlanGrant(String id, UUID workspaceId) {
		pruneAssetMovePlans();
		AssetMovePlanGrant grant = assetMovePlanGrants.get(id);
		if (grant == null)
			throw new AssetMoveException("ASSET_MOVE_PLAN_INVALID", "The asset move plan is missing or expired");
		if (!grant.workspaceId().equals(workspaceId))
			throw new AssetMoveException("ASSET_MOVE_PLAN_WORKSPACE_MISMATCH",
					"The asset move plan belongs to a different workspace");
		return grant;
	}

	private AssetImportBatchPlanGrant assetImportBatchPlanGrant(String id, UUID workspaceId) {
		pruneAssetImportGrants();
		AssetImportBatchPlanGrant grant = assetImportBatchPlanGrants.get(id);
		if (grant == null)
			throw new AssetImportException("ASSET_IMPORT_BATCH_PLAN_INVALID",
					"The asset import batch plan is missing or expired");
		if (!grant.workspaceId().equals(workspaceId))
			throw new AssetImportException("ASSET_IMPORT_BATCH_PLAN_WORKSPACE_MISMATCH",
					"The asset import batch plan belongs to a different workspace");
		return grant;
	}

	private QueryResult previewAssetMove(Query query, WorkspaceState state) {
		if (history == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_MOVE_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_move_recovery_unavailable",
					"Asset move requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(query.workspaceId());
		if (root == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset move.", null, null));
		try {
			String sourceAssetId = requiredString(query.payload(), "sourceAssetId");
			String targetRelativePath = requiredString(query.payload(), "targetRelativePath");
			AssetMovePlan plan = new AssetMoveService(new AssetWorkspaceService(root), history)
					.preview(sourceAssetId, targetRelativePath);
			String planToken = ids.get().toString();
			Instant expiresAt = clock.instant().plus(ASSET_MOVE_PLAN_TTL);
			assetMovePlanGrants.put(planToken, new AssetMovePlanGrant(planToken, query.workspaceId(), plan, expiresAt));
			pruneAssetMovePlans();
			JsonObject data = plan.toJson();
			data.addProperty("planToken", planToken);
			data.addProperty("expiresAt", expiresAt.toString());
			return querySuccess(query, state.revision(), data);
		} catch (AssetMoveException exception) {
			return queryFailure(query, state.revision(), diagnostic(exception.code(),
					"diagnostic.asset_move_preview_failed", exception.getMessage(), null, null));
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
	}

	private CommandOutcome moveAsset(Command command, RequestContext context) {
		if (history == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_MOVE_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_move_recovery_unavailable",
					"Asset move requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(command.workspaceId());
		if (root == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset move.", null, null));
		AssetMovePlanGrant approved;
		try {
			approved = assetMovePlanGrant(requiredString(command.payload(), "planToken"), command.workspaceId());
		} catch (AssetMoveException exception) {
			return failed(command, currentRevision(command.workspaceId()), diagnostic(exception.code(),
					"diagnostic.asset_move_failed", exception.getMessage(), null, null));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		if (!approved.plan().canApply())
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_MOVE_NOT_APPLICABLE",
					"diagnostic.asset_move_failed", "The reviewed asset move is blocked.", "/planToken", null));

		AssetMoveService mover = new AssetMoveService(new AssetWorkspaceService(root), history);
		TransactionResult<AssetMoveMutation> transaction = store.transact(command.workspaceId(),
				command.expectedRevision(), state -> {
			try {
				AssetMoveService.ApplyResult applied = mover.apply(approved.plan(), context.actor(),
						command.payload().has("clientMutationId") ? command.payload().get("clientMutationId").getAsString()
								: command.requestId().toString());
				Diagnostic revisionFailure = persistAssetRevision(state, command, applied.recoveryPoint());
				if (revisionFailure != null) return Decision.abort(AssetMoveMutation.rejected(revisionFailure));
				return Decision.commit(AssetMoveMutation.success(applied, state.nextEventSequence()),
						List.of("/" + approved.plan().sourceRelativePath(), "/" + applied.asset().relativePath()));
			} catch (AssetMoveException exception) {
				return Decision.abort(AssetMoveMutation.rejected(diagnostic(exception.code(),
						"diagnostic.asset_move_failed", exception.getMessage(), null, null)));
			} catch (LocalHistoryException exception) {
				return Decision.abort(AssetMoveMutation.rejected(failureDiagnostic(command,
						"RECOVERY_POINT_FAILED", "diagnostic.recovery_point_failed",
						"The required recovery point could not be created; the workspace was not changed.",
						null, null, exception)));
			}
		});
		CommandOutcome conflict = checkFailure(command, transaction);
		if (conflict != null) return conflict;
		AssetMoveMutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());

		assetMovePlanGrants.remove(approved.id());
		AssetReferenceGraph refreshed = assetProjections.scan(root);
		AssetHealthReport refreshedHealth = assetProjections.health(refreshed,
				store.read(command.workspaceId()).orElseThrow());
		JsonObject data = new JsonObject();
		data.addProperty("complete", true);
		data.addProperty("sourceRelativePath", approved.plan().sourceRelativePath());
		data.addProperty("targetRelativePath", mutation.applied().asset().relativePath());
		data.addProperty("rewrittenReferences", mutation.applied().rewrittenReferences());
		data.add("asset", asset(mutation.applied().asset(),
				refreshedHealth.findById(mutation.applied().asset().id()).orElseThrow()));
		data.add("health", GSON.toJsonTree(refreshedHealth.summary()));
		Event event = event(command, transaction.revision(), mutation.sequence(), "asset_moved", data.deepCopy());
		return new CommandOutcome(result(command, "committed", transaction.revision(), mutation.applied().recoveryPoint(),
				JsonNull.INSTANCE, data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private record AssetDeletePlanGrant(String id, UUID workspaceId, List<String> assetIds,
			dev.copperbench.assets.AssetDeletePlan plan, Instant expiresAt) {
	}

	private record AssetDeleteMutation(dev.copperbench.assets.AssetDeleteService.ApplyResult applied, long sequence,
			Diagnostic diagnostic) {
	}

	/** Generator outputs are recreated on the next generation, so deleting them does not remove anything. */
	private java.util.function.Predicate<String> generatorOwnedAsset() {
		Map<String, String> ownership = mutations.workspaceSourceOwnership();
		return relative -> ownership.entrySet().stream().anyMatch(entry -> entry.getValue().equals("generated")
				&& (entry.getKey().endsWith("/") ? relative.startsWith(entry.getKey()) : relative.equals(entry.getKey())));
	}

	private AssetDeletePlanGrant assetDeletePlanGrant(String id, UUID workspaceId) {
		Instant now = clock.instant();
		assetDeletePlanGrants.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
		AssetDeletePlanGrant grant = assetDeletePlanGrants.get(id);
		if (grant == null || !grant.workspaceId().equals(workspaceId))
			throw new dev.copperbench.assets.AssetDeleteService.AssetDeleteException("ASSET_DELETE_PLAN_INVALID",
					"The asset delete preview is missing or expired. Preview the deletion again.");
		return grant;
	}

	private static List<String> deleteAssetIds(JsonObject payload) {
		JsonElement raw = payload.get("assetIds");
		if (raw == null || !raw.isJsonArray()) throw new IllegalArgumentException("assetIds must be an array of asset IDs");
		List<String> assetIds = new ArrayList<>();
		for (JsonElement id : raw.getAsJsonArray()) {
			if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString())
				throw new IllegalArgumentException("assetIds must contain asset ID strings");
			assetIds.add(id.getAsString());
		}
		return assetIds;
	}

	private QueryResult previewAssetDelete(Query query, WorkspaceState state) {
		if (history == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_DELETE_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_delete_recovery_unavailable",
					"Asset deletion requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(query.workspaceId());
		if (root == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset deletion.", null, null));
		try {
			List<String> assetIds = deleteAssetIds(query.payload());
			AssetReferenceGraph graph = assetProjections.scan(root);
			dev.copperbench.assets.AssetDeletePlan plan = new dev.copperbench.assets.AssetDeleteService(
					new AssetWorkspaceService(root), history, generatorOwnedAsset())
					.preview(assetIds, graph, assetProjections.health(graph, state));
			String planToken = ids.get().toString();
			Instant expiresAt = clock.instant().plus(ASSET_MOVE_PLAN_TTL);
			assetDeletePlanGrants.put(planToken, new AssetDeletePlanGrant(planToken, query.workspaceId(), assetIds, plan, expiresAt));
			JsonObject data = plan.toJson();
			data.addProperty("planToken", planToken);
			data.addProperty("expiresAt", expiresAt.toString());
			return querySuccess(query, state.revision(), data);
		} catch (dev.copperbench.assets.AssetDeleteService.AssetDeleteException exception) {
			return queryFailure(query, state.revision(), diagnostic(exception.code(),
					"diagnostic.asset_delete_preview_failed", exception.getMessage(), "/assetIds", null));
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
	}

	private CommandOutcome deleteAsset(Command command, RequestContext context) {
		if (history == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_DELETE_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_delete_recovery_unavailable",
					"Asset deletion requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(command.workspaceId());
		if (root == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset deletion.", null, null));
		AssetDeletePlanGrant approved;
		boolean confirmed;
		try {
			approved = assetDeletePlanGrant(requiredString(command.payload(), "planToken"), command.workspaceId());
			JsonElement confirmation = command.payload().get("confirmAffectedReferences");
			if (confirmation != null && (!confirmation.isJsonPrimitive() || !confirmation.getAsJsonPrimitive().isBoolean()))
				throw new IllegalArgumentException("confirmAffectedReferences must be a boolean");
			confirmed = confirmation != null && confirmation.getAsBoolean();
		} catch (dev.copperbench.assets.AssetDeleteService.AssetDeleteException exception) {
			return failed(command, currentRevision(command.workspaceId()), diagnostic(exception.code(),
					"diagnostic.asset_delete_failed", exception.getMessage(), "/planToken", null));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		var deleter = new dev.copperbench.assets.AssetDeleteService(new AssetWorkspaceService(root), history, generatorOwnedAsset());
		String taskId = command.payload().has("clientMutationId") ? command.payload().get("clientMutationId").getAsString()
				: command.requestId().toString();
		TransactionResult<AssetDeleteMutation> transaction = store.transact(command.workspaceId(),
				command.expectedRevision(), state -> {
			try {
				// Re-read usage inside the transaction so the deletion matches the workspace it changes.
				AssetReferenceGraph graph = assetProjections.scan(root);
				var current = deleter.preview(approved.assetIds(), graph, assetProjections.health(graph, state));
				var applied = deleter.apply(approved.plan(), current, confirmed, context.actor(), taskId);
				Diagnostic revisionFailure = persistAssetRevision(state, command, applied.recoveryPoint());
				if (revisionFailure != null) return Decision.abort(new AssetDeleteMutation(null, 0, revisionFailure));
				return Decision.commit(new AssetDeleteMutation(applied, state.nextEventSequence(), null),
						applied.deletedPaths().stream().map(path -> "/" + path).toList());
			} catch (dev.copperbench.assets.AssetDeleteService.AssetDeleteException exception) {
				return Decision.abort(new AssetDeleteMutation(null, 0, diagnostic(exception.code(),
						"diagnostic.asset_delete_failed", exception.getMessage(),
						exception.code().equals("ASSET_DELETE_CONFIRMATION_REQUIRED") ? "/confirmAffectedReferences" : null, null)));
			} catch (LocalHistoryException exception) {
				return Decision.abort(new AssetDeleteMutation(null, 0, failureDiagnostic(command,
						"RECOVERY_POINT_FAILED", "diagnostic.recovery_point_failed",
						"The required recovery point could not be created; the workspace was not changed.",
						null, null, exception)));
			}
		});
		CommandOutcome conflict = checkFailure(command, transaction);
		if (conflict != null) return conflict;
		AssetDeleteMutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());

		assetDeletePlanGrants.remove(approved.id());
		AssetReferenceGraph refreshed = assetProjections.scan(root);
		AssetHealthReport refreshedHealth = assetProjections.health(refreshed, store.read(command.workspaceId()).orElseThrow());
		JsonObject data = new JsonObject();
		data.addProperty("complete", true);
		data.add("deletedPaths", GSON.toJsonTree(mutation.applied().deletedPaths()));
		data.add("deletedAssetIds", GSON.toJsonTree(approved.plan().entries().stream()
				.map(dev.copperbench.assets.AssetDeletePlan.Entry::assetId).toList()));
		data.add("health", GSON.toJsonTree(refreshedHealth.summary()));
		Event event = event(command, transaction.revision(), mutation.sequence(), "asset_deleted", data.deepCopy());
		return new CommandOutcome(result(command, "committed", transaction.revision(), mutation.applied().recoveryPoint(),
				JsonNull.INSTANCE, data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private QueryResult previewAssetImport(Query query, WorkspaceState state) {
		if (history == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_IMPORT_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_import_recovery_unavailable",
					"Asset import requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(query.workspaceId());
		if (root == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset import.", null, null));
		try {
			String sourceGrantId = requiredString(query.payload(), "sourceGrantId");
			String targetRelativePath = requiredString(query.payload(), "targetRelativePath");
			AssetImportSourceGrant sourceGrant = assetImportSourceGrant(sourceGrantId);
			AssetImportPlan plan = new AssetImportService(new AssetWorkspaceService(root), history)
					.preview(sourceGrant.source(), targetRelativePath);
			String planToken = ids.get().toString();
			Instant expiresAt = clock.instant().plus(ASSET_IMPORT_GRANT_TTL);
			assetImportPlanGrants.put(planToken,
					new AssetImportPlanGrant(planToken, query.workspaceId(), sourceGrantId, plan, expiresAt));
			JsonObject data = plan.toJson();
			data.addProperty("planToken", planToken);
			data.addProperty("expiresAt", expiresAt.toString());
			data.addProperty("requiresReplacementConfirmation", plan.conflict() == AssetImportPlan.Conflict.REPLACE);
			return querySuccess(query, state.revision(), data);
		} catch (AssetImportException exception) {
			return queryFailure(query, state.revision(), diagnostic(exception.code(),
					"diagnostic.asset_import_preview_failed", exception.getMessage(), null, null));
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
	}

	private CommandOutcome importAsset(Command command, RequestContext context) {
		if (history == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_IMPORT_RECOVERY_UNAVAILABLE",
					"diagnostic.asset_import_recovery_unavailable",
					"Asset import requires local-history recovery, which is unavailable in this session.", null, null));
		Path root = workspaceRoot(command.workspaceId());
		if (root == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset import.", null, null));
		AssetImportPlanGrant approved;
		boolean confirmReplace;
		try {
			approved = assetImportPlanGrant(requiredString(command.payload(), "planToken"), command.workspaceId());
			confirmReplace = command.payload().has("confirmReplace") && command.payload().get("confirmReplace").isJsonPrimitive()
					&& command.payload().getAsJsonPrimitive("confirmReplace").isBoolean()
					&& command.payload().getAsJsonPrimitive("confirmReplace").getAsBoolean();
		} catch (AssetImportException exception) {
			return failed(command, currentRevision(command.workspaceId()), diagnostic(exception.code(),
					"diagnostic.asset_import_failed", exception.getMessage(), null, null));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		if (approved.plan().conflict() == AssetImportPlan.Conflict.REPLACE && !confirmReplace)
			return failed(command, currentRevision(command.workspaceId()), diagnostic(
					"ASSET_IMPORT_REPLACE_CONFIRMATION_REQUIRED", "diagnostic.asset_import_replace_confirmation_required",
					"Replacing an existing asset requires explicit confirmation after preview.",
					"/confirmReplace", null));

		AssetImportService importer = new AssetImportService(new AssetWorkspaceService(root), history);
		TransactionResult<AssetImportMutation> transaction = store.transact(command.workspaceId(),
				command.expectedRevision(), state -> {
			try {
				AssetImportService.ApplyResult applied = importer.apply(approved.plan(), context.actor(),
						command.payload().has("clientMutationId") ? command.payload().get("clientMutationId").getAsString()
								: command.requestId().toString());
				Diagnostic revisionFailure = persistAssetRevision(state, command, applied.recoveryPoint());
				if (revisionFailure != null) return Decision.abort(AssetImportMutation.rejected(revisionFailure));
				return Decision.commit(AssetImportMutation.success(applied, state.nextEventSequence()),
						List.of("/" + applied.asset().relativePath()));
			} catch (AssetImportException exception) {
				return Decision.abort(AssetImportMutation.rejected(diagnostic(exception.code(),
						"diagnostic.asset_import_failed", exception.getMessage(), null, null)));
			} catch (LocalHistoryException exception) {
				return Decision.abort(AssetImportMutation.rejected(failureDiagnostic(command,
						"RECOVERY_POINT_FAILED", "diagnostic.recovery_point_failed",
						"The required recovery point could not be created; the workspace was not changed.",
						null, null, exception)));
			}
		});
		CommandOutcome conflict = checkFailure(command, transaction);
		if (conflict != null) return conflict;
		AssetImportMutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());

		assetImportPlanGrants.remove(approved.id());
		assetImportSourceGrants.remove(approved.sourceGrantId());
		AssetReferenceGraph refreshed = assetProjections.scan(root);
		AssetHealthReport refreshedHealth = assetProjections.health(refreshed,
				store.read(command.workspaceId()).orElseThrow());
		JsonObject data = new JsonObject();
		data.addProperty("complete", true);
		data.addProperty("conflict", mutation.applied().conflict().name());
		data.add("asset", asset(mutation.applied().asset(),
				refreshedHealth.findById(mutation.applied().asset().id()).orElseThrow()));
		data.add("health", GSON.toJsonTree(refreshedHealth.summary()));
		Event event = event(command, transaction.revision(), mutation.sequence(), "asset_imported", data.deepCopy());
		return new CommandOutcome(result(command, "committed", transaction.revision(), mutation.applied().recoveryPoint(),
				JsonNull.INSTANCE, data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	/** The file transaction and its durable revision must succeed before the store commits. */
	private Diagnostic persistAssetRevision(WorkspaceState state, Command command, RecoveryPoint recoveryPoint) {
		try {
			mutations.persistRestoredRevision(state, state.revision() + 1);
			return null;
		} catch (Exception failure) {
			try {
				history.restore(recoveryPoint.id());
				if (reloader != null) reloader.reload(state.id());
			} catch (Exception rollback) {
				failure.addSuppressed(rollback);
			}
			return failureDiagnostic(command, "WORKSPACE_PERSISTENCE_FAILED", "diagnostic.workspace_persistence_failed",
					"The asset change could not be committed. Inspect the recovery point and logs.", null, null, failure);
		}
	}

	private static boolean isElementReferenceField(String elementType, String fieldName) {
		Field reflected = stage12Field(elementType, fieldName);
		if (reflected != null) {
			if (reflected.getType().getSimpleName().equals("MItemBlock")
					|| reflected.getType().getSimpleName().equals("ProfessionEntry")) return true;
			if (reflected.isAnnotationPresent(ModElementReference.class)
					&& !reflected.getType().isArray() && !Collection.class.isAssignableFrom(reflected.getType())) return true;
		}
		return switch (elementType) {
			case "biome" -> Set.of("groundBlock", "undergroundBlock", "underwaterBlock", "treeStem", "treeBranch",
					"treeVines", "treeFruits").contains(fieldName);
			case "dimension" -> Set.of("mainFillerBlock", "fluidBlock", "portalFrame").contains(fieldName);
			default -> false;
		};
	}

	private static Class<?> structuredCollectionItem(Field field) {
		if (field == null || !Collection.class.isAssignableFrom(field.getType())
				|| simpleReferenceCollectionItem(field) != null) return null;
		Class<?> itemClass = collectionItemClass(field);
		if (itemClass == null || itemClass.getName().startsWith("java.")) return null;
		return itemClass;
	}

	private static Class<?> stage12StorageClass(String elementType) {
		return switch (elementType) {
			case "recipe" -> net.mcreator.element.types.Recipe.class;
			case "biome" -> Biome.class;
			case "dimension" -> Dimension.class;
			case "livingentity" -> net.mcreator.element.types.LivingEntity.class;
			case "gui" -> net.mcreator.element.types.GUI.class;
			case "overlay" -> net.mcreator.element.types.Overlay.class;
			case "projectile" -> net.mcreator.element.types.Projectile.class;
			case "specialentity" -> net.mcreator.element.types.SpecialEntity.class;
			case "feature" -> net.mcreator.element.types.Feature.class;
			case "structure" -> net.mcreator.element.types.Structure.class;
			case "fluid" -> net.mcreator.element.types.Fluid.class;
			case "plant" -> net.mcreator.element.types.Plant.class;
			case "armor" -> net.mcreator.element.types.Armor.class;
			case "armortrim" -> net.mcreator.element.types.ArmorTrim.class;
			case "tool" -> net.mcreator.element.types.Tool.class;
			case "itemextension" -> net.mcreator.element.types.ItemExtension.class;
			case "attribute" -> net.mcreator.element.types.Attribute.class;
			case "bannerpattern" -> net.mcreator.element.types.BannerPattern.class;
			case "command" -> net.mcreator.element.types.Command.class;
			case "damagetype" -> net.mcreator.element.types.DamageType.class;
			case "enchantment" -> net.mcreator.element.types.Enchantment.class;
			case "gamerule" -> net.mcreator.element.types.GameRule.class;
			case "keybind" -> net.mcreator.element.types.KeyBinding.class;
			case "painting" -> net.mcreator.element.types.Painting.class;
			case "particle" -> net.mcreator.element.types.Particle.class;
			case "potion" -> net.mcreator.element.types.Potion.class;
			case "potioneffect" -> net.mcreator.element.types.PotionEffect.class;
			case "tab" -> net.mcreator.element.types.Tab.class;
			case "villagerprofession" -> net.mcreator.element.types.VillagerProfession.class;
			case "villagertrade" -> net.mcreator.element.types.VillagerTrade.class;
			case "code" -> net.mcreator.element.types.CustomElement.class;
			default -> null;
		};
	}

	private static Field stage12Field(String elementType, String fieldName) {
		if (elementType.equals("block") && BlockFieldContract.DEFINITION_FIELDS.contains(fieldName))
			return BlockFieldContract.field(fieldName);
		Class<?> storageClass = elementType.equals("item") ? net.mcreator.element.types.Item.class : stage12StorageClass(elementType);
		if (storageClass == null) return null;
		try {
			Field field = storageClass.getField(fieldName);
			return Modifier.isStatic(field.getModifiers()) ? null : field;
		} catch (NoSuchFieldException ignored) {
			return null;
		}
	}

	private static Field conditionalField(String elementType, String fieldName) {
		Field field = stage12Field(elementType, fieldName);
		return field != null && field.isAnnotationPresent(NonNullIf.class) ? field : null;
	}

	private static Class<?> stage12ConditionalValidationClass(String elementType) {
		return switch (elementType) {
			case "biome" -> Biome.class;
			case "dimension" -> Dimension.class;
			case "structure" -> net.mcreator.element.types.Structure.class;
			case "fluid" -> net.mcreator.element.types.Fluid.class;
			case "plant" -> net.mcreator.element.types.Plant.class;
			default -> null;
		};
	}

	private void appendMissingStage12Fields(JsonObject values, JsonArray target, boolean readOnly, String elementType,
			WorkspaceState state) {
		Class<?> storageClass = Set.of("item", "block", "recipe").contains(elementType) && tracks.requiresPreview(optionalString(state.generator(), "id"))
                ? (elementType.equals("block") ? net.mcreator.element.types.Block.class : elementType.equals("recipe") ? net.mcreator.element.types.Recipe.class : net.mcreator.element.types.Item.class) : stage12StorageClass(elementType);
		if (storageClass == null) return;
		Set<String> existing = new HashSet<>();
		for (JsonElement raw : target)
			existing.add(raw.getAsJsonObject().get("path").getAsString());
		for (Field reflected : storageClass.getFields()) {
			if (Modifier.isStatic(reflected.getModifiers()) || reflected.isSynthetic()) continue;
            if (!PreviewElementFields.writable(optionalString(state.generator(), "id"), elementType, reflected.getName())) continue;
			String path = "/" + reflected.getName();
			if (existing.contains(path) || values.has(reflected.getName())) continue;
            JsonElement defaultValue = JsonNull.INSTANCE;
            if (tracks.requiresPreview(optionalString(state.generator(), "id")) && Set.of("item", "block", "recipe").contains(elementType)) {
                try { defaultValue = ElementFieldCodec.gson().toJsonTree(reflected.get(elementType.equals("block")
                        ? StructuredElementDefaults.block(null, null, "") : elementType.equals("recipe") ? StructuredElementDefaults.recipe(null, null, "") : StructuredElementDefaults.item(null, null, "")), reflected.getGenericType()); }
                catch (IllegalAccessException exception) { throw new IllegalStateException(exception); }
            }
            target.add(editorField(path, displayName(reflected.getName()), defaultValue, readOnly, elementType, state));
		}
	}

	private static JsonObject conditionalMetadata(String elementType, String fieldName) {
		Field field = conditionalField(elementType, fieldName);
		return FieldInputProjection.condition(field);
	}

	private static boolean jsonTruthy(JsonElement value) {
		if (value == null || value.isJsonNull()) return false;
		if (!value.isJsonPrimitive()) return true;
		if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
		if (value.getAsJsonPrimitive().isNumber()) return value.getAsDouble() != 0;
		return !value.getAsString().isBlank();
	}

	private static String conditionFieldName(String expression) {
		String condition = expression == null ? "" : expression.trim();
		if (condition.startsWith("!")) condition = condition.substring(1).trim();
		for (String operator : List.of("#?=", "#=", "%=")) {
			int index = condition.indexOf(operator);
			if (index >= 0) return condition.substring(0, index).trim();
		}
		return condition;
	}

	static boolean conditionExpressionMatches(JsonObject values, String expression) {
		String condition = expression == null ? "" : expression.trim();
		boolean negate = condition.startsWith("!");
		if (negate) condition = condition.substring(1).trim();
		boolean result;
		try {
			int index;
			if ((index = condition.indexOf("#?=")) >= 0) {
				JsonElement value = values.get(condition.substring(0, index).trim());
				if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) result = false;
				else {
					int actual = value.getAsInt();
					result = java.util.Arrays.stream(condition.substring(index + 3).trim().split(","))
							.map(String::trim).mapToInt(Integer::parseInt).anyMatch(candidate -> candidate == actual);
				}
			} else if ((index = condition.indexOf("#=")) >= 0) {
				JsonElement value = values.get(condition.substring(0, index).trim());
				result = value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
						&& value.getAsInt() == Integer.parseInt(condition.substring(index + 2).trim());
			} else if ((index = condition.indexOf("%=")) >= 0) {
				JsonElement value = values.get(condition.substring(0, index).trim());
				result = value != null && value.isJsonPrimitive()
						&& condition.substring(index + 2).trim().equals(value.getAsString());
			} else {
				result = jsonTruthy(values.get(condition));
			}
		} catch (RuntimeException ignored) {
			result = false;
		}
		return negate ? !result : result;
	}

	private static boolean missingConditionalValue(JsonElement value) {
		if (value == null || value.isJsonNull()) return true;
		if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) return value.getAsString().isBlank();
		if (value.isJsonArray()) return value.getAsJsonArray().isEmpty();
		return false;
	}

	private static boolean isElementReferenceListField(String elementType, String fieldName) {
		Field reflected = stage12Field(elementType, fieldName);
		if (reflected != null && reflected.isAnnotationPresent(ModElementReference.class)
				&& Collection.class.isAssignableFrom(reflected.getType())
				&& simpleReferenceCollectionItem(reflected) != null) return true;
		return elementType.equals("dimension")
				&& Set.of("biomesInDimension", "biomesInDimensionCaves").contains(fieldName);
	}

	private static Class<?> collectionItemClass(Field field) {
		if (field == null || !Collection.class.isAssignableFrom(field.getType())) return null;
		Type genericType = field.getGenericType();
		if (!(genericType instanceof ParameterizedType parameterizedType)) return null;
		Type[] arguments = parameterizedType.getActualTypeArguments();
		if (arguments.length != 1) return null;
		return arguments[0] instanceof Class<?> itemClass ? itemClass : null;
	}

	private static Class<?> simpleReferenceCollectionItem(Field field) {
		Class<?> itemClass = collectionItemClass(field);
		if (itemClass == null) return null;
		return switch (itemClass.getSimpleName()) {
			case "String", "MItemBlock", "BiomeEntry", "EnchantmentEntry", "EntityEntry", "FluidEntry", "TabEntry" -> itemClass;
			default -> null;
		};
	}

	private static List<String> elementReferenceDefaults(String fieldName) {
		return switch (fieldName) {
			case "groundBlock" -> List.of("Blocks.GRASS", "Blocks.DIRT#0", "Blocks.STONE#0");
			case "undergroundBlock" -> List.of("Blocks.DIRT#0", "Blocks.STONE#0");
			case "underwaterBlock" -> List.of("Blocks.DIRT#0", "Blocks.GRAVEL", "Blocks.SAND");
			case "fluidBlock" -> List.of("Blocks.WATER", "Blocks.LAVA");
			case "mainFillerBlock", "portalFrame" -> List.of("Blocks.STONE#0", "Blocks.OBSIDIAN");
			default -> List.of();
		};
	}

	public WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks,
			WorkspaceMutationGateway mutations, Clock clock, Supplier<UUID> ids) {
		this(store, tasks, mutations, null, null, clock, ids);
	}

	public WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks,
			WorkspaceMutationGateway mutations, LocalHistoryService history, WorkspaceStateReloader reloader,
			Clock clock, Supplier<UUID> ids) {
		this(store, tasks, mutations, history, reloader, null, clock, ids);
	}

	public WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks,
			WorkspaceMutationGateway mutations, LocalHistoryService history, WorkspaceStateReloader reloader,
			Function<UUID, Path> workspaceRoots, Clock clock, Supplier<UUID> ids) {
		this(store, tasks, mutations, history, reloader, workspaceRoots, clock, ids, true);
	}

	WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks,
			WorkspaceMutationGateway mutations, LocalHistoryService history, WorkspaceStateReloader reloader,
			Function<UUID, Path> workspaceRoots, Clock clock, Supplier<UUID> ids, boolean subscribeTaskEvents) {
		this(store, tasks, mutations, history, reloader, workspaceRoots, clock, ids, subscribeTaskEvents,
				TaskAuthorizationStore.productDefault(clock));
	}

	public WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks,
			WorkspaceMutationGateway mutations, LocalHistoryService history, WorkspaceStateReloader reloader,
			Function<UUID, Path> workspaceRoots, Clock clock, Supplier<UUID> ids, TaskAuthorizationStore authorizations) {
		this(store, tasks, mutations, history, reloader, workspaceRoots, clock, ids, true, authorizations);
	}

	private WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks,
			WorkspaceMutationGateway mutations, LocalHistoryService history, WorkspaceStateReloader reloader,
			Function<UUID, Path> workspaceRoots, Clock clock, Supplier<UUID> ids, boolean subscribeTaskEvents,
			TaskAuthorizationStore authorizations) {
		this(store, tasks, mutations, history, reloader, workspaceRoots, clock, ids, subscribeTaskEvents,
				authorizations, dev.copperbench.tracks.PreviewCapabilityCatalog.official());
	}

	WorkspaceApplicationService(RevisionedWorkspaceStore store, WorkspaceTaskGateway tasks,
			WorkspaceMutationGateway mutations, LocalHistoryService history, WorkspaceStateReloader reloader,
			Function<UUID, Path> workspaceRoots, Clock clock, Supplier<UUID> ids, boolean subscribeTaskEvents,
			TaskAuthorizationStore authorizations, dev.copperbench.tracks.PreviewCapabilityCatalog previewEvidence) {
		this.store = store;
		this.tasks = tasks;
		this.mutations = mutations;
		this.history = history;
		this.reloader = reloader;
		this.tracks = VersionTrackCatalog.official();
		this.previews = new PreviewAccess(store, this.tracks, previewEvidence);
		this.migrations = new LoaderMigrationService(this.tracks);
		this.rebuilds = new LoaderMigrationRebuildService(this.tracks, Path.of(".").toAbsolutePath().normalize());
		this.imports = new UpstreamWorkspaceImportService();
		this.workspaceRoots = workspaceRoots;
		this.clock = clock;
		this.ids = ids;
		this.installedPlugins = InstalledPluginInventoryService.productDefault();
		this.workspaceCreation = new WorkspaceCreationService(this.tracks);
		this.plans = new WorkspacePlanEngine(store, tasks, mutations, history, clock, ids);
		this.localTemplates = LocalWorkspaceTemplateService.productDefault(clock);
		this.taskAuthorizations = Objects.requireNonNull(authorizations);
		if (subscribeTaskEvents)
			tasks.subscribeTaskEvents(this::publishTaskEvent);
	}

	/**
	 * Subscribes to retained asynchronous task events. The returned handle is
	 * idempotent and may be closed when a browser page or client disconnects.
	 */
	public AutoCloseable subscribeEvents(UUID workspaceId, long afterSequence, Consumer<Event> listener) {
		if (afterSequence < 0)
			throw new IllegalArgumentException("afterSequence must be non-negative");
		if (listener == null)
			throw new NullPointerException("listener");
		if (store.read(workspaceId).isEmpty())
			throw new IllegalArgumentException("Workspace not found: " + workspaceId);
		return eventStream(workspaceId).subscribe(afterSequence, listener);
	}

	/** Managed lifecycle used by the desktop Blockbench bridge without giving the bridge direct history access. */
	public BlockbenchProcessService.EditLifecycle blockbenchEditLifecycle(UUID workspaceId) {
		Objects.requireNonNull(workspaceId, "workspaceId");
		if (store.read(workspaceId).isEmpty())
			throw new IllegalArgumentException("Workspace not found: " + workspaceId);
		return new BlockbenchProcessService.EditLifecycle() {
			@Override public Path modelingEdit(UUID taskId) { return modeling(workspaceId).editingFile(taskId); }

			@Override public BlockbenchProcessService.PreparedEdit prepare(AssetDescriptor asset) {
				return prepareBlockbenchEdit(workspaceId, asset);
			}

			@Override public BlockbenchProcessService.Completion complete(BlockbenchProcessService.PreparedEdit prepared,
					AssetDescriptor current) {
				return completeBlockbenchEdit(workspaceId, prepared, current);
			}
		};
	}

	private BlockbenchProcessService.PreparedEdit prepareBlockbenchEdit(UUID workspaceId, AssetDescriptor asset) {
		if (history == null)
			throw new BlockbenchBridgeException("BLOCKBENCH_RECOVERY_UNAVAILABLE",
					"Blockbench editing requires local-history recovery");
		Path root = workspaceRoot(workspaceId);
		if (root == null)
			throw new BlockbenchBridgeException("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"The workspace root is unavailable for Blockbench editing");
		AssetDescriptor indexed = new AssetWorkspaceService(root).findById(asset.id()).orElseThrow(() ->
				new BlockbenchBridgeException("ASSET_NOT_FOUND",
						"The selected Blockbench asset is no longer indexed"));
		if (!indexed.relativePath().equals(asset.relativePath()) || !indexed.sha256().equals(asset.sha256()))
			throw new BlockbenchBridgeException("BLOCKBENCH_ASSET_STALE",
					"The selected Blockbench asset changed before the editor was launched");
		TransactionResult<BlockbenchPreparation> coordinated = null;
		for (int attempt = 0; attempt < 3; attempt++) {
			WorkspaceState state = store.read(workspaceId).orElseThrow(() ->
					new BlockbenchBridgeException("WORKSPACE_NOT_FOUND",
							"The workspace closed before the Blockbench edit could be prepared"));
			RecoveryPoint recovery;
			try {
				// A full history snapshot can be slow. Revalidate the revision afterwards instead of blocking readers.
				recovery = history.createRecoveryPoint(new RecoveryPointRequest(
						"Before Blockbench edit: " + asset.relativePath(), UiCore.Actor.UI,
						"blockbench:" + asset.id(), RecoveryPointSource.BLOCKBENCH));
			} catch (LocalHistoryException exception) {
				throw new BlockbenchBridgeException("BLOCKBENCH_RECOVERY_FAILED",
						"Could not create the required pre-Blockbench recovery point");
			}
			AssetDescriptor current = new AssetWorkspaceService(root).findByRelativePath(asset.relativePath())
					.orElseThrow(() -> new BlockbenchBridgeException("ASSET_NOT_FOUND",
							"The selected Blockbench asset is no longer indexed"));
			if (!current.sha256().equals(asset.sha256()))
				throw new BlockbenchBridgeException("BLOCKBENCH_ASSET_STALE",
						"The selected Blockbench asset changed while its recovery point was being prepared");
			coordinated = store.coordinate(workspaceId, state.revision(), candidate -> {
				BlockbenchPreparation preparation = new BlockbenchPreparation(recovery, candidate.revision(), candidate.nextEventSequence());
				JsonObject payload = new JsonObject();
				payload.add("recoveryPoint", recoveryPoint(recovery));
				publishRetainedEvent(new Event("event", UiCore.SCHEMA_VERSION, ids.get(), workspaceId, preparation.revision(),
						preparation.sequence(), clock.instant().toString(), "recovery_point_created", null, payload));
				return preparation;
			});
			if (coordinated.status() == TransactionResult.Status.COORDINATED) break;
			if (coordinated.status() != TransactionResult.Status.CONFLICT) break;
		}
		if (coordinated == null || coordinated.status() != TransactionResult.Status.COORDINATED)
			throw new BlockbenchBridgeException("BLOCKBENCH_PREPARE_CONFLICT",
					"Could not prepare the Blockbench edit against a stable workspace revision");

		BlockbenchPreparation preparation = coordinated.value();
		return new BlockbenchProcessService.PreparedEdit(preparation.recoveryPoint().id(), preparation.revision(), asset.id(),
				asset.relativePath(), asset.sha256());
	}

	private BlockbenchProcessService.Completion completeBlockbenchEdit(UUID workspaceId,
			BlockbenchProcessService.PreparedEdit prepared, AssetDescriptor current) {
		if (prepared == null)
			throw new BlockbenchBridgeException("BLOCKBENCH_EDIT_NOT_PREPARED",
					"The Blockbench edit has no prepared recovery state");
		Objects.requireNonNull(current, "current");
		if (!prepared.assetId().equals(current.id()) || !prepared.relativePath().equals(current.relativePath()))
			throw new BlockbenchBridgeException("BLOCKBENCH_ASSET_IDENTITY_CHANGED",
					"The Blockbench asset identity changed while the editor was open");
		if (prepared.openedSha256().equals(current.sha256()))
			return new BlockbenchProcessService.Completion(prepared.recoveryPointId(),
					store.read(workspaceId).orElseThrow().revision());

		Path root = workspaceRoot(workspaceId);
		if (root == null)
			throw new BlockbenchBridgeException("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"The workspace root is unavailable while completing the Blockbench edit");
		AssetDescriptor indexed = new AssetWorkspaceService(root).findByRelativePath(current.relativePath())
				.orElseThrow(() -> new BlockbenchBridgeException("ASSET_MISSING_AFTER_BLOCKBENCH",
						"The edited Blockbench asset is no longer indexed"));
		if (!indexed.sha256().equals(current.sha256()))
			throw new BlockbenchBridgeException("BLOCKBENCH_ASSET_STALE",
					"The edited asset changed again while its Blockbench result was being finalized");

		AssetReferenceGraph refreshed = assetProjections.scan(root);
		AssetHealthReport health = assetProjections.health(refreshed, store.read(workspaceId).orElseThrow());
		AssetDescriptor refreshedAsset = refreshed.assets().stream()
				.filter(asset -> asset.relativePath().equals(current.relativePath())).findFirst().orElseThrow();
		JsonObject payload = new JsonObject();
		payload.addProperty("assetId", refreshedAsset.id());
		payload.addProperty("relativePath", refreshedAsset.relativePath());
		payload.addProperty("openedSha256", prepared.openedSha256());
		payload.addProperty("currentSha256", refreshedAsset.sha256());
		payload.addProperty("recoveryPointId", prepared.recoveryPointId());
		payload.add("asset", asset(refreshedAsset, health.findById(refreshedAsset.id()).orElseThrow()));
		payload.add("health", GSON.toJsonTree(health.summary()));
		TransactionResult<Long> committed = null;
		for (int attempt = 0; attempt < 3; attempt++) {
			WorkspaceState state = store.read(workspaceId).orElseThrow(() ->
					new BlockbenchBridgeException("WORKSPACE_NOT_FOUND",
							"The workspace closed before the Blockbench edit could be finalized"));
			committed = store.transact(workspaceId, state.revision(), candidate -> {
				try { mutations.persistRestoredRevision(candidate, candidate.revision() + 1); }
				catch (Exception failure) {
					try { mutations.persistRestoredRevision(candidate, candidate.revision()); }
					catch (Exception rollback) { failure.addSuppressed(rollback); }
					LOG.warn("Could not persist external asset edit revision", failure);
					throw new BlockbenchBridgeException("BLOCKBENCH_REVISION_COMMIT_FAILED",
							"Could not persist the external edit revision; the edited asset was preserved");
				}
				long sequence = candidate.nextEventSequence();
				publishRetainedEvent(new Event("event", UiCore.SCHEMA_VERSION, ids.get(), workspaceId, candidate.revision() + 1,
						sequence, clock.instant().toString(), "asset_external_edit_committed", null, payload));
				return Decision.commit(sequence, List.of("/" + current.relativePath()));
			});
			if (committed.status() == TransactionResult.Status.COMMITTED) break;
			if (committed.status() != TransactionResult.Status.CONFLICT) break;
		}
		if (committed == null || committed.status() != TransactionResult.Status.COMMITTED)
			throw new BlockbenchBridgeException("BLOCKBENCH_REVISION_COMMIT_FAILED",
					"Could not register the external Blockbench edit as a workspace revision");

		return new BlockbenchProcessService.Completion(prepared.recoveryPointId(), committed.revision());
	}


	/**
	 * Creates a short-lived capability for a file explicitly selected by the native desktop host.
	 * The returned grant never exposes the selected absolute path to browser code.
	 */
	public AssetImportSelectionGrant grantAssetImportSource(Path source) {
		Objects.requireNonNull(source, "source");
		try {
			Path real = source.toRealPath();
			if (!Files.isRegularFile(real))
				throw new AssetImportException("ASSET_IMPORT_SOURCE_UNAVAILABLE", "Selected import source is not a file");
			String id = ids.get().toString();
			Instant expiresAt = clock.instant().plus(ASSET_IMPORT_GRANT_TTL);
			assetImportSourceGrants.put(id, new AssetImportSourceGrant(id, real, expiresAt));
			pruneAssetImportGrants();
			return new AssetImportSelectionGrant(id, real.getFileName().toString(), Files.size(real), expiresAt.toString());
		} catch (AssetImportException exception) {
			throw exception;
		} catch (Exception exception) {
			throw new AssetImportException("ASSET_IMPORT_SOURCE_UNAVAILABLE", "Selected import source is unavailable",
					exception);
		}
	}

	private void pruneAssetImportGrants() {
		Instant now = clock.instant();
		assetImportSourceGrants.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
		assetImportPlanGrants.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
		assetImportBatchPlanGrants.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
	}

	private AssetImportSourceGrant assetImportSourceGrant(String id) {
		pruneAssetImportGrants();
		AssetImportSourceGrant grant = assetImportSourceGrants.get(id);
		if (grant == null)
			throw new AssetImportException("ASSET_IMPORT_SOURCE_GRANT_INVALID",
					"The selected asset source grant is missing or expired");
		return grant;
	}

	private AssetImportPlanGrant assetImportPlanGrant(String id, UUID workspaceId) {
		pruneAssetImportGrants();
		AssetImportPlanGrant grant = assetImportPlanGrants.get(id);
		if (grant == null)
			throw new AssetImportException("ASSET_IMPORT_PLAN_INVALID", "The asset import plan is missing or expired");
		if (!grant.workspaceId().equals(workspaceId))
			throw new AssetImportException("ASSET_IMPORT_PLAN_WORKSPACE_MISMATCH",
					"The asset import plan belongs to a different workspace");
		return grant;
	}

	private void publishTaskEvent(WorkspaceTaskGateway.TaskEvent taskEvent) {
		JsonObject payload = new JsonObject();
		switch (taskEvent.event()) {
			case "task_progressed", "task_completed" -> {
				if (taskEvent.task() == null)
					return;
				payload.add("task", taskEvent.task());
			}
			case "task_log_appended" -> {
				payload.addProperty("taskId", taskEvent.taskId().toString());
				payload.add("entries", GSON.toJsonTree(taskEvent.entries()));
			}
			case "diagnostics_changed" -> {
				JsonObject counts = taskEvent.task() != null && taskEvent.task().has("diagnostics")
						? taskEvent.task().getAsJsonObject("diagnostics") : counts();
				payload.add("counts", counts.deepCopy());
				payload.add("diagnostics", taskDiagnosticProjection(taskEvent.diagnostics()));
			}
			default -> {
				return;
			}
		}
		store.nextEventSequence(taskEvent.workspaceId(), (revision, sequence) ->
				publishRetainedEvent(new Event("event", UiCore.SCHEMA_VERSION, ids.get(), taskEvent.workspaceId(),
						revision, sequence, clock.instant().toString(), taskEvent.event(), null, payload)));
	}

	private WorkspaceEventStream eventStream(UUID workspaceId) {
		return eventStreams.computeIfAbsent(workspaceId, ignored -> new WorkspaceEventStream(TASK_EVENT_HISTORY_LIMIT));
	}

	private void publishRetainedEvent(Event event) {
		eventStream(event.workspaceId()).publish(event);
	}

	/** External scripting commands must notify existing desktop event subscribers too. */
	public CommandOutcome executeAndPublish(Command command, RequestContext context) {
		return execute(command, context, true);
	}

	/** Separate required-case contract; commands retain the caller's permission and authorization checks. */
	public JsonObject acceptance(UUID workspaceId, UUID requestId, JsonObject request, RequestContext context) {
		return dev.copperbench.core.contract.AcceptanceExtension.dispatch(requestId, workspaceId, request,
				command -> executeAndPublish(command, new RequestContext(context.actor(), context.permission(), true, context.previewGeneratorId())),
				query -> query(query, context),
				taskId -> dev.copperbench.generator.RequiredCaseEvidence.recorded(workspaceRoot(workspaceId), workspaceId, taskId),
				task -> dev.copperbench.generator.AcceptanceDiagnostics.recorded(workspaceRoot(workspaceId), workspaceId, task));
	}

	/** Negotiates preview choice without granting permission, approval, task authority or EULA acceptance. */
	public JsonObject preview(UUID workspaceId, UUID requestId, JsonObject request, RequestContext context) {
		return previews.dispatch(workspaceId, requestId, request, context, this::executeAndPublish,
				(value, selected) -> acceptance(workspaceId, requestId, value, selected));
	}

	/** Read-only version-copy upgrade contract, separate from loader migration. */
	public JsonObject versionCopyUpgrade(UUID workspaceId, UUID requestId, JsonObject request, RequestContext context) {
		if (store.read(workspaceId).filter(state -> GradleProjectOperations.KIND.equals(state.kind())).isPresent())
			return VersionCopyUpgradeAccess.unavailable(workspaceId, requestId, GradleProjectOperations.UNAVAILABLE,
					gradleProjectText(store.read(workspaceId).orElseThrow(), GradleProjectOperations.UNAVAILABLE).fallback());
		if (request.has("supportedVersions") && request.get("supportedVersions").isJsonArray()
				&& request.getAsJsonArray("supportedVersions").asList().stream().anyMatch(v -> v.isJsonPrimitive()
				&& v.getAsJsonPrimitive().isString() && "2".equals(v.getAsString())))
			return VersionCopyExecutionAccess.dispatch(workspaceId, requestId, request, context, store, workspaceRoots, mutations, previews, taskAuthorizations, tasks);
		return VersionCopyUpgradeAccess.dispatch(workspaceId, requestId, request, store, workspaceRoots, mutations::elementIdentity);
	}

	public CommandOutcome execute(Command command, RequestContext context) {
		return execute(command, context, false);
	}

	private CommandOutcome execute(Command command, RequestContext context, boolean publishEvents) {
		if (!context.acceptanceExtension() && (command.payload().has("requiredCases") || command.payload().has("requireRequiredCases"))) {
			JsonObject args = new JsonObject(); args.addProperty("detail", "Use the negotiated required_cases extension.");
			return failed(command, currentRevision(command.workspaceId()), diagnostic("ACCEPTANCE_NEGOTIATION_REQUIRED",
					"diagnostic.acceptance_request", "Acceptance request rejected: {detail}", args, null, null));
		}
		if (context.permission() == PermissionProfile.READ_ONLY
				&& command.operation() != Operation.VALIDATE_WORKSPACE)
			return denied(command, context.permission(), PermissionProfile.WORKSPACE);
		var coordinated = store.coordinate(command.workspaceId(), currentRevision(command.workspaceId()), state -> {
			Diagnostic refusal = gradleProjectRefusal(state, command.operation());
			if (refusal != null) return failed(command, state.revision(), refusal);
			String reason;
			try {
				boolean preview = context.previewGeneratorId() != null
						|| tracks.requiresPreview(optionalString(state.generator(), "id"))
						|| tracks.requiresPreview(previews.target(command, state));
				if (preview && !PreviewAccess.control(command.operation()) && command.expectedRevision() != state.revision())
					return checkFailure(command, store.coordinate(command.workspaceId(), command.expectedRevision(), ignored -> false));
				reason = previews.rejection(command, context, state);
			}
			catch (IllegalArgumentException | IllegalStateException | NullPointerException exception) {
				return failed(command, state.revision(), invalidPayload(exception.getMessage()));
			}
			if (!reason.isEmpty())
				return failed(command, state.revision(), diagnostic(reason, "diagnostic." + reason.toLowerCase(Locale.ROOT),
						"Preview operation rejected: " + reason, null, null));
			// Cancellation waits for a worker which may still need the workspace store.
			// Keep access checks coordinated, but release the store before waiting for cleanup.
			if (command.operation() == Operation.CANCEL_TASK) return null;
			CommandOutcome outcome = executeAllowed(command, context);
			if (publishEvents) outcome.events().forEach(this::publishRetainedEvent);
			return outcome;
		});
		CommandOutcome failure = checkFailure(command, coordinated);
		if (failure != null) return failure;
		return coordinated.value() == null && command.operation() == Operation.CANCEL_TASK
				? cancelTask(command, publishEvents) : coordinated.value();
	}

	private CommandOutcome executeAllowed(Command command, RequestContext context) {
		if (command.payload().has("taskAuthorizationId") && command.operation() != Operation.CANCEL_TASK
				&& command.operation() != Operation.REVOKE_TASK_AUTHORIZATION) {
			var decision = taskAuthorization(command);
			if (!decision.allowed()) return taskAuthorizationDenied(command, context, decision.code());
		}

		return switch (command.operation()) {
			case CREATE_TASK_AUTHORIZATION -> createTaskAuthorization(command, context);
			case REVOKE_TASK_AUTHORIZATION -> revokeTaskAuthorization(command, context);
			case CREATE_WORKSPACE -> createWorkspace(command, context);
			case CREATE_MOD_ELEMENT -> create(command, context);
			case UPDATE_MOD_ELEMENT -> update(command, context);
			case UPDATE_WORKSPACE_FILE -> updateWorkspaceFile(command, context);
			case SET_MOD_ELEMENT_SOURCE_MANAGEMENT -> setSourceManagement(command, context);
			case DELETE_MOD_ELEMENT -> delete(command, context);
			case UPDATE_PROCEDURE -> updateProcedure(command, context);
			case CREATE_REGISTRY_ENTRY, UPDATE_REGISTRY_ENTRY, DELETE_REGISTRY_ENTRY, RENAME_REGISTRY_ENTRY ->
					mutateRegistry(command, context);
			case VALIDATE_WORKSPACE, GENERATE_WORKSPACE, BUILD_WORKSPACE, EXPORT_WORKSPACE, RUN_CLIENT, RUN_DATAGEN ->
					startTask(command);
			case RUN_GAMETEST -> runGameTest(command, context);
			case PREPARE_GAME_TESTS -> prepareGameTests(command, context);
			case RUN_SERVER -> runServer(command, context);
			case PUBLISH_DATAGEN_OUTPUT -> publishDatagenOutput(command, context);
			case CREATE_LOCAL_TEMPLATE -> createLocalTemplate(command, context);
			case CANCEL_TASK -> cancelTask(command);
			case CREATE_RECOVERY_POINT -> createRecoveryPoint(command, context);
			case RESTORE_RECOVERY_POINT -> restoreRecoveryPoint(command, context);
			case EXECUTE_LOADER_MIGRATION -> executeLoaderMigration(command, context);
			case IMPORT_UPSTREAM_WORKSPACE -> importUpstreamWorkspace(command, context);
			case CREATE_PUBLISH_BATCH -> createPublishBatch(command, context);
			case PREPARE_RESOURCE_PACK_CLIENT -> prepareResourcePackClient(command, context);
			case IMPORT_ASSET -> importAsset(command, context);
			case BEGIN_BLOCKBENCH_TASK, FINISH_BLOCKBENCH_TASK, CANCEL_BLOCKBENCH_TASK -> modelingTask(command, context);
			case IMPORT_BLOCKBENCH_TASK -> importModelingTask(command, context);
			case RECOVER_BLOCKBENCH_IMPORT -> recoverModelingImport(command, context);
			case BIND_BLOCKBENCH_MODEL -> bindModelingResult(command, context);
			case IMPORT_ASSET_BATCH -> importAssetBatch(command, context);
			case MOVE_ASSET -> moveAsset(command, context);
			case DELETE_ASSET -> deleteAsset(command, context);
			case APPLY_WORKSPACE_PLAN -> plans.apply(command, context);
			default -> failed(command, 0, diagnostic("UNSUPPORTED_OPERATION", "diagnostic.unsupported_operation",
					"The requested operation is not supported.", null, null));
		};
	}

	public QueryResult query(Query query, RequestContext context) {
		WorkspaceState state = store.read(query.workspaceId()).orElse(null);
		if (state == null)
			return queryFailure(query, 0, workspaceNotFound());
		Diagnostic refusal = gradleProjectRefusal(state, query.operation());
		if (refusal != null)
			return queryFailure(query, state.revision(), refusal);
		try {
			return switch (query.operation()) {
				case LIST_TASK_AUTHORIZATIONS -> listTaskAuthorizations(query, state, context);
				case GET_WORKBENCH -> querySuccess(query, state.revision(), workbench(state, context));
				case GET_WORKSPACE_ENVIRONMENT -> workspaceEnvironment(query, state);
				case GET_WORKSPACE_DOCTOR -> {
					if (!query.payload().isEmpty())
						yield queryFailure(query, state.revision(), invalidPayload("get_workspace_doctor accepts an empty payload"));
					yield querySuccess(query, state.revision(), GradleProjectOperations.KIND.equals(state.kind())
							? WorkspaceDoctor.inspectProject(workspaceRoot(state.id()), optionalString(state.generator(), "id"),
									GradleProjectOperations.problems(state), () -> tasks.environment(state.id()))
							: WorkspaceDoctor.inspect(workspaceRoot(state.id()),
							optionalString(state.generator(), "id"), () -> tasks.environment(state.id())));
				}
				case PREVIEW_GENERATION -> previewGeneration(query, state);
				case GET_MOD_ELEMENT_FIELD_CONTRACT, GET_FIELD_REFERENCE_OPTIONS -> fieldContract(query, state);
				case GET_BLOCKBENCH_ENVIRONMENT -> {
					JsonObject environment = new dev.copperbench.assets.BlockbenchEnvironmentService().inspect(query.payload());
					environment.addProperty("managedModelingTasksAvailable", history != null && workspaceRoot(query.workspaceId()) != null);
					environment.addProperty("modelingTaskScope", "java_block_export_import");
					environment.addProperty("automaticModelImportAvailable", history != null && workspaceRoot(query.workspaceId()) != null);
					yield querySuccess(query, state.revision(), environment);
				}
				case GET_WORKSPACE_HEALTH -> querySuccess(query, state.revision(), workspaceHealth(query, state));
				case LIST_NEW_WORKSPACE_GENERATORS -> querySuccess(query, state.revision(), newWorkspaceGenerators());
				case LIST_ASSETS -> listAssets(query, state);
				case GET_ASSET_PREVIEW -> {
					try {
						Path root = workspaceRoot(query.workspaceId());
						if (root == null) throw new IllegalArgumentException("Workspace root is unavailable.");
						yield querySuccess(query, state.revision(), AssetPreviewService.preview(root, assetProjections.scan(root),
								requiredString(query.payload(), "assetId"), requiredString(query.payload(), "expectedSha256")));
					} catch (java.io.IOException | IllegalArgumentException | IllegalStateException exception) {
						JsonObject args = new JsonObject(); args.addProperty("detail", exception.getMessage());
						yield queryFailure(query, state.revision(), diagnostic("ASSET_PREVIEW_UNAVAILABLE", "diagnostic.asset_query_failed",
								exception.getMessage(), args, null, null));
					}
				}
				case GET_BLOCKBENCH_TASK -> querySuccess(query, state.revision(), modelingTaskProjection(state, modeling(query.workspaceId()).get(
						UUID.fromString(requiredString(query.payload(), "taskId")))));
				case LIST_BLOCKBENCH_TASKS -> {
					JsonObject result = modeling(query.workspaceId()).list();
					for (JsonElement task : result.getAsJsonArray("tasks")) modelingTaskProjection(state, task.getAsJsonObject());
					yield querySuccess(query, state.revision(), result);
				}
				case PREVIEW_BLOCKBENCH_IMPORT -> previewModelingImport(query, state);
				case PREVIEW_ASSET_IMPORT -> previewAssetImport(query, state);
				case PREVIEW_ASSET_IMPORT_BATCH -> previewAssetImportBatch(query, state);
				case PREVIEW_ASSET_MOVE -> previewAssetMove(query, state);
				case PREVIEW_ASSET_DELETE -> previewAssetDelete(query, state);
				case LIST_MOD_ELEMENTS -> querySuccess(query, state.revision(), elementList(state, query.payload()));
				case GET_MOD_ELEMENT_EDITOR -> editor(query, state, context);
				case GET_ELEMENT_VISUAL_PREVIEW -> elementVisualPreview(query, state);
				case PREVIEW_MOD_ELEMENT_CHANGE -> preview(query, state);
				case GET_PROCEDURE_EDITOR -> procedureEditor(query, state, context);
				case PREVIEW_PROCEDURE_CHANGE -> previewProcedure(query, state);
				case GET_WORKSPACE_REFERENCES -> workspaceReferences(query, state);
				case LIST_WORKSPACE_FILES, READ_WORKSPACE_FILE, GET_WORKSPACE_SOURCE_INDEX -> workspaceSources(query, state, context);
				case LIST_WORKSPACE_REGISTRIES -> listRegistries(query, state);
				case PREVIEW_REGISTRY_RENAME -> previewRegistryRename(query, state);
				case LIST_LOCAL_TEMPLATES -> querySuccess(query, state.revision(), localTemplates.list());
				case PREVIEW_LOCAL_TEMPLATE_INSTANTIATION -> previewLocalTemplateInstantiation(query, state, context);
				case PLAN_PROCEDURE_REFACTOR -> planProcedureRefactor(query, state, context);
				case PLAN_WORKSPACE_CHANGES -> plans.plan(query, context);
				case PREVIEW_WORKSPACE_PLAN -> plans.preview(query, context);
				case GET_TASK -> task(query, state);
				case PREVIEW_DATAGEN_OUTPUT -> previewDatagenOutput(query, state);
				case GET_HISTORY -> historyList(query, state);
				case GET_DIFF -> historyDiff(query, state);
				case PREVIEW_RECOVERY_RESTORE -> previewRecoveryRestore(query, state);
				case GET_VERSION_TRACKS -> querySuccess(query, state.revision(), versionTracks(state));
				case GET_RELEASE_NOTES -> querySuccess(query, state.revision(), ReleaseManifest.official());
				case PREVIEW_LOADER_MIGRATION -> previewLoaderMigration(query, state);
				case PREVIEW_UPSTREAM_IMPORT -> previewUpstreamImport(query, state);
				case LIST_PUBLISH_BATCHES -> listPublishBatches(query, state);
				case LIST_INSTALLED_PLUGINS -> querySuccess(query, state.revision(), installedPlugins.list());
				case GET_ELEMENT_COVERAGE -> querySuccess(query, state.revision(), ElementCoverageCatalog.toJson());
				case GET_UPSTREAM_TOOLS -> querySuccess(query, state.revision(), UpstreamToolCatalog.toJson());
				default -> queryFailure(query, state.revision(), diagnostic("UNSUPPORTED_OPERATION",
						"diagnostic.unsupported_operation", "The requested operation is not supported.", null, null));
			};
		} catch (BlockbenchBridgeException exception) {
			return queryFailure(query, state.revision(), modelingDiagnostic(exception));
		} catch (ListCursorException exception) {
			return queryFailure(query, state.revision(), diagnostic(exception.code(),
					"diagnostic.list_cursor_invalid", exception.getMessage(), null, null));
		} catch (RuntimeException exception) {
			LOG.debug("Copperbench query payload rejected for {}", query.operation(), exception);
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
	}

	private dev.copperbench.assets.BlockbenchModelingService modeling(UUID workspaceId) {
		Path root = workspaceRoot(workspaceId);
		if (root == null) throw new BlockbenchBridgeException("MODEL_WORKSPACE_UNAVAILABLE", "The modeling workspace is unavailable");
		return new dev.copperbench.assets.BlockbenchModelingService(root, workspaceId, history, clock);
	}

	private JsonObject modelingTaskProjection(WorkspaceState state, JsonObject task) {
		if (!task.has("elementContext")) return task;
		JsonObject context = task.getAsJsonObject("elementContext");
		Element element = state.element(UUID.fromString(context.get("elementId").getAsString()));
		JsonObject binding = new JsonObject();
		binding.addProperty("state", element == null ? "element_missing" : element.ownership().equals("manual") ? "manual" : "unbound");
		if (element != null && !element.ownership().equals("manual") && element.values().has("modelResource")
				&& !element.values().get("modelResource").isJsonNull()) {
			String resource = element.values().get("modelResource").getAsString();
			binding.addProperty("modelResource", resource);
			if ("imported".equals(task.get("state").getAsString()) && task.has("importFiles")) {
				for (JsonElement raw : task.getAsJsonArray("importFiles")) {
					String path = raw.getAsJsonObject().get("targetRelativePath").getAsString();
					String expected = "src/main/resources/assets/" + resource.replace(":", "/models/") + ".json";
					if (path.equals(expected)) binding.addProperty("state", "bound");
				}
			}
		}
		task.add("binding", binding);
		return task;
	}

	private Diagnostic modelingDiagnostic(BlockbenchBridgeException exception) {
		JsonObject args = new JsonObject();
		args.addProperty("detail", exception.getMessage());
		String key = switch (exception.code()) {
			case "MODEL_EDIT_CHANGED" -> "diagnostic.model_edit_changed";
			case "MODEL_TEXTURE_ATLAS_PATH" -> "diagnostic.model_texture_atlas_path";
			default -> "diagnostic.blockbench_task_detail";
		};
		return diagnostic(exception.code(), key, exception.getMessage(), args, null, null);
	}

	private JsonObject modelingElementContext(WorkspaceState state, UUID elementId) {
		Element element = state.element(elementId);
		if (element == null || !Set.of("block", "item").contains(element.type()) || element.ownership().equals("manual"))
			throw new BlockbenchBridgeException("MODEL_BINDING_UNSUPPORTED", "Select a generated block or item; handwritten elements require explicit model registration in their source");
		String namespace = dev.copperbench.core.workspace.WorkspaceModIdentity.resolve(state);
		JsonObject context = new JsonObject();
		context.addProperty("elementId", elementId.toString());
		context.addProperty("name", element.name());
		context.addProperty("type", element.type());
		context.addProperty("namespace", namespace);
		context.addProperty("modelResource", namespace + ":custom/" + element.name());
		context.addProperty("textureDirectory", "src/main/resources/assets/" + namespace + "/textures/" + element.type());
		return context;
	}

	private dev.copperbench.assets.BlockbenchImportService modelingImporter(UUID workspaceId) {
		Path root = workspaceRoot(workspaceId);
		if (root == null) throw new BlockbenchBridgeException("MODEL_WORKSPACE_UNAVAILABLE", "The modeling workspace is unavailable");
		return new dev.copperbench.assets.BlockbenchImportService(root, workspaceId, history, clock);
	}

	private QueryResult previewModelingImport(Query query, WorkspaceState state) {
		modelingImportGrants.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(clock.instant()));
		if (modelingImportGrants.size() >= 128) throw new BlockbenchBridgeException("MODEL_PREVIEW_LIMIT", "Too many active previews; retry after they expire");
		var importer = modelingImporter(query.workspaceId());
		UUID taskId = UUID.fromString(requiredString(query.payload(), "taskId"));
		JsonArray outputs = query.payload().getAsJsonArray("outputs");
		JsonObject task = modeling(query.workspaceId()).get(taskId);
		String elementId = query.payload().has("elementId") ? requiredString(query.payload(), "elementId")
				: task.has("elementContext") ? task.getAsJsonObject("elementContext").get("elementId").getAsString() : null;
		if (outputs == null && elementId != null) {
			Element target = state.element(UUID.fromString(elementId));
			if (target == null || !Set.of("block", "item").contains(target.type()) || target.ownership().equals("manual"))
				throw new BlockbenchBridgeException("MODEL_BINDING_UNSUPPORTED", "Select a generated block or item before previewing automatic export mappings");
			outputs = importer.suggestOutputs(taskId, dev.copperbench.core.workspace.WorkspaceModIdentity.resolve(state), target.name());
		}
		var plan = importer.preview(taskId, outputs);
		Instant expiresAt = clock.instant().plus(Duration.ofMinutes(15));
		modelingImportGrants.put(plan.token(), new ModelingImportGrant(query.workspaceId(), plan, expiresAt));
		JsonObject data = plan.toJson(); data.addProperty("expiresAt", expiresAt.toString());
		return querySuccess(query, state.revision(), data);
	}

	private CommandOutcome importModelingTask(Command command, RequestContext context) {
		try {
			UUID id = UUID.fromString(requiredString(command.payload(), "taskId"));
			String token = requiredString(command.payload(), "planToken");
			var importer = modelingImporter(command.workspaceId());
			if ("imported".equals(modeling(command.workspaceId()).get(id).get("state").getAsString())) {
				JsonObject receipt = importer.replay(id, token); receipt.addProperty("idempotentReplay", true);
				return modelingImportOutcome(command, "completed", currentRevision(command.workspaceId()), receipt, List.of());
			}
			ModelingImportGrant grant = modelingImportGrants.get(token);
			if (grant == null || !grant.workspaceId().equals(command.workspaceId()) || !grant.plan().taskId().equals(id)
					|| !grant.expiresAt().isAfter(clock.instant())) throw new BlockbenchBridgeException("MODEL_PREVIEW_EXPIRED", "Preview this task import again");
			if (grant.plan().batch().replaceCount() > 0 && !(command.payload().has("confirmReplace")
					&& command.payload().get("confirmReplace").isJsonPrimitive()
					&& command.payload().getAsJsonPrimitive("confirmReplace").isBoolean()
					&& command.payload().get("confirmReplace").getAsBoolean()))
				throw new BlockbenchBridgeException("MODEL_REPLACEMENT_CONFIRMATION", "Explicitly confirm the replacements shown in the preview");
			AtomicReference<Diagnostic> rejection = new AtomicReference<>();
			AtomicReference<Long> sequence = new AtomicReference<>();
			var transaction = store.transact(command.workspaceId(), command.expectedRevision(), state -> {
				try {
					JsonObject imported = importer.apply(grant.plan(), context.actor(), state.revision() + 1,
							modelingRevisionCommit(state));
					sequence.set(state.nextEventSequence());
					return Decision.commit(imported, grant.plan().batch().items().stream().map(item -> "/" + item.targetRelativePath()).toList());
				} catch (BlockbenchBridgeException exception) {
					rejection.set(modelingDiagnostic(exception));
					return Decision.abort(new JsonObject());
				}
			});
			CommandOutcome conflict = checkFailure(command, transaction); if (conflict != null) return conflict;
			if (rejection.get() != null) return failed(command, transaction.revision(), rejection.get());
			modelingImportGrants.remove(token);
			JsonObject data = transaction.value();
			AssetReferenceGraph graph = assetProjections.scan(workspaceRoot(command.workspaceId()));
			AssetHealthReport health = assetProjections.health(graph, store.read(command.workspaceId()).orElseThrow());
			JsonArray importedAssets = new JsonArray();
			for (AssetDescriptor asset : graph.assets()) if (grant.plan().batch().items().stream().anyMatch(item -> item.targetRelativePath().equals(asset.relativePath())))
				importedAssets.add(asset(asset, health.findById(asset.id()).orElseThrow()));
			data.add("assets", importedAssets); data.add("health", GSON.toJsonTree(health.summary()));
			data.addProperty("complete", true); data.addProperty("importedCount", grant.plan().batch().changedCount());
			data.addProperty("createCount", grant.plan().batch().createCount()); data.addProperty("replaceCount", grant.plan().batch().replaceCount());
			data.addProperty("skippedIdenticalCount", grant.plan().batch().identicalCount());
			return modelingImportOutcome(command, "committed", transaction.revision(), data,
					List.of(event(command, transaction.revision(), sequence.get(), "assets_imported", data.deepCopy())));
		} catch (BlockbenchBridgeException exception) {
			return failed(command, currentRevision(command.workspaceId()), modelingDiagnostic(exception));
		} catch (RuntimeException exception) { return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage())); }
	}

	private CommandOutcome bindModelingResult(Command command, RequestContext context) {
		try {
			UUID taskId = UUID.fromString(requiredString(command.payload(), "taskId"));
			UUID elementId = UUID.fromString(requiredString(command.payload(), "elementId"));
			String resource = requiredString(command.payload(), "modelResource");
			if (!modelingImporter(command.workspaceId()).modelResources(taskId).contains(resource))
				throw new BlockbenchBridgeException("MODEL_BINDING_NOT_IMPORTED", "Select a game model from this task's verified import receipt");
			String[] modelParts = resource.split(":", 2);
			Path gameModel = workspaceRoot(command.workspaceId()).resolve("src/main/resources/assets/" + modelParts[0] + "/models/" + modelParts[1] + ".json");
			if (!Files.isRegularFile(gameModel)) throw new BlockbenchBridgeException("MODEL_BINDING_LAYOUT", "Element binding requires imports under src/main/resources/assets");
			WorkspaceState state = store.read(command.workspaceId()).orElseThrow();
			Element element = state.element(elementId);
			if (element == null || !Set.of("block", "item").contains(element.type()))
				throw new BlockbenchBridgeException("MODEL_BINDING_ELEMENT", "Bind Java block/item models to a block or item element");
			if (element.ownership().equals("manual"))
				throw new BlockbenchBridgeException("MODEL_BINDING_UNSUPPORTED", "Handwritten elements require explicit model registration in their source");
			String modId = dev.copperbench.core.workspace.WorkspaceModIdentity.resolve(state);
			if (Set.of(modId + ":block/" + element.name(), modId + ":item/" + element.name()).contains(resource))
				throw new BlockbenchBridgeException("MODEL_BINDING_SELF_REFERENCE", "Import the custom model under a distinct name, for example custom/lamp, to avoid a generated model referring to itself");
			if (element.values().has("modelResource") && resource.equals(element.values().get("modelResource").getAsString())) {
				JsonObject data = new JsonObject(); data.addProperty("elementId", elementId.toString()); data.addProperty("modelResource", resource);
				return modelingImportOutcome(command, "completed", state.revision(), data, List.of());
			}
			JsonObject payload = new JsonObject(); payload.addProperty("elementId", elementId.toString());
			payload.addProperty("clientMutationId", command.requestId().toString());
			if (command.payload().has("taskAuthorizationId")) payload.add("taskAuthorizationId", command.payload().get("taskAuthorizationId"));
			JsonObject change = new JsonObject(); change.addProperty("path", "/modelResource"); change.addProperty("value", resource);
			JsonArray changes = new JsonArray(); changes.add(change); payload.add("changes", changes);
			return update(Command.of(command.requestId(), command.workspaceId(), command.expectedRevision(), command.operation(), payload), context);
		} catch (BlockbenchBridgeException exception) {
			return failed(command, currentRevision(command.workspaceId()), modelingDiagnostic(exception));
		} catch (RuntimeException exception) { return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage())); }
	}

	private CommandOutcome recoverModelingImport(Command command, RequestContext context) {
		try {
			var transaction = store.transact(command.workspaceId(), command.expectedRevision(), state -> {
				JsonObject result = modelingImporter(command.workspaceId()).recover(UUID.fromString(requiredString(command.payload(), "taskId")),
						context.actor(), modelingRevisionCommit(state));
				return Decision.commit(result, List.of("/assets"));
			});
			CommandOutcome conflict = checkFailure(command, transaction); if (conflict != null) return conflict;
			return modelingImportOutcome(command, "committed", transaction.revision(), transaction.value(), List.of());
		} catch (BlockbenchBridgeException exception) {
			return failed(command, currentRevision(command.workspaceId()), modelingDiagnostic(exception));
		} catch (RuntimeException exception) { return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage())); }
	}

	private CommandOutcome modelingImportOutcome(Command command, String status, long revision, JsonObject data, List<Event> events) {
		return new CommandOutcome(new CommandResult("command_result", UiCore.SCHEMA_VERSION, command.requestId(), command.workspaceId(),
				command.operation(), status, revision, data.has("importRecoveryPointId") ? data.get("importRecoveryPointId").getAsString() : null,
				JsonNull.INSTANCE, data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), events);
	}

	private dev.copperbench.assets.BlockbenchImportService.RevisionCommit modelingRevisionCommit(WorkspaceState state) {
		long previousRevision = state.revision();
		return new dev.copperbench.assets.BlockbenchImportService.RevisionCommit() {
			public void commit() throws Exception { mutations.persistRestoredRevision(state, previousRevision + 1); }
			public void rollback() throws Exception { mutations.persistRestoredRevision(state, previousRevision); }
		};
	}

	private CommandOutcome modelingTask(Command command, RequestContext context) {
		try {
			Set<String> allowed = new HashSet<>(Set.of("taskId", "clientMutationId", "taskAuthorizationId"));
			if (command.operation() == Operation.BEGIN_BLOCKBENCH_TASK) allowed.addAll(Set.of("assetId", "targetRelativePath", "elementId"));
			if (command.operation() == Operation.FINISH_BLOCKBENCH_TASK) allowed.add("savedSha256");
			if (!allowed.containsAll(command.payload().keySet())) throw new IllegalArgumentException("Unsupported modeling task property");
			UUID taskId = UUID.fromString(requiredString(command.payload(), "taskId"));
			var transaction = store.coordinate(command.workspaceId(), command.expectedRevision(), state -> {
				var service = modeling(command.workspaceId());
				return switch (command.operation()) {
					case BEGIN_BLOCKBENCH_TASK -> {
						JsonObject elementContext = command.payload().has("elementId")
								? modelingElementContext(state, UUID.fromString(requiredString(command.payload(), "elementId"))) : null;
						String assetId = command.payload().has("assetId") ? requiredString(command.payload(), "assetId") : null;
						String target = command.payload().has("targetRelativePath") ? requiredString(command.payload(), "targetRelativePath") : null;
						if (assetId == null && target == null && elementContext != null)
							target = "models/blockbench/" + elementContext.get("name").getAsString() + ".bbmodel";
						yield service.begin(taskId, assetId, target, state.revision(), context.actor(), elementContext);
					}
					case FINISH_BLOCKBENCH_TASK -> service.finish(taskId, requiredString(command.payload(), "savedSha256"), context.actor());
					case CANCEL_BLOCKBENCH_TASK -> service.cancel(taskId, context.actor());
					default -> throw new IllegalArgumentException("Unsupported modeling operation");
				};
			});
			CommandOutcome conflict = checkFailure(command, transaction);
			if (conflict != null) return conflict;
			JsonObject data = transaction.value();
			return new CommandOutcome(new CommandResult("command_result", UiCore.SCHEMA_VERSION, command.requestId(),
					command.workspaceId(), command.operation(), "completed", transaction.revision(),
					data.get("recoveryPointId").getAsString(), JsonNull.INSTANCE, data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of());
		} catch (BlockbenchBridgeException exception) {
			return failed(command, currentRevision(command.workspaceId()), modelingDiagnostic(exception));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
	}

	private QueryResult listAssets(Query query, WorkspaceState state) {
		Path root = workspaceRoot(query.workspaceId());
		if (root == null)
			return queryFailure(query, state.revision(), diagnostic("ASSET_WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.asset_workspace_root_unavailable",
					"The workspace root is not available for asset indexing.", null, null));
		try {
			AssetProjectionService.Observation observation = assetProjections.read(root, state);
			return new QueryResult("query_result", UiCore.SCHEMA_VERSION, query.requestId(), query.workspaceId(),
					query.operation(), "succeeded", state.revision(), observation.projection(), observation.diagnostics());
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query, "ASSET_QUERY_FAILED",
					"diagnostic.asset_query_failed", "The workspace asset index could not be read.", null, null,
					exception));
		}
	}

	private CommandOutcome createWorkspace(Command command, RequestContext context) {
		if (!approved(command, context))
			return approvalRequired(command, context, "Creating a workspace writes a new folder and requires confirmation.");
		String generatorId;
		String modName;
		String modId;
		String packageName;
		String workspaceFolderPath;
		Path importArchive;
		try {
			generatorId = requiredString(command.payload(), "generatorId");
			modName = requiredString(command.payload(), "modName");
			modId = requiredString(command.payload(), "modId");
			packageName = optionalString(command.payload(), "packageName");
			workspaceFolderPath = requiredString(command.payload(), "workspaceFolderPath");
			String archive = optionalString(command.payload(), "importArchivePath");
			importArchive = archive == null ? null : Path.of(archive);
			if (importArchive != null && !importArchive.isAbsolute())
				throw new IllegalArgumentException("importArchivePath must be an absolute path to a .zip file");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		if (packageName == null || packageName.isBlank())
			packageName = "net.mcreator." + modId.replaceAll("[^a-z0-9_]", "");
		String version = optionalString(command.payload(), "version");
		String effectivePackageName = packageName;
		TransactionResult<WorkspaceCreationMutation> coordinated;
		try {
			coordinated = store.coordinate(command.workspaceId(), command.expectedRevision(), state -> {
				WorkspaceCreationService.CreationResult created = workspaceCreation.create(generatorId, modName, modId,
						effectivePackageName, workspaceFolderPath, version, context.previewGeneratorId() != null, importArchive);
				return new WorkspaceCreationMutation(created, created.complete() ? state.nextEventSequence() : 0);
			});
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"WORKSPACE_CREATE_FAILED",
					"diagnostic.workspace_create_failed", "The workspace could not be created.", "/workspaceFolderPath",
					null, exception));
		}
		CommandOutcome conflict = checkFailure(command, coordinated);
		if (conflict != null)
			return conflict;
		WorkspaceCreationService.CreationResult created = coordinated.value().creation();
		if (!created.complete()) {
			List<Diagnostic> diagnostics = new ArrayList<>();
			for (String code : created.diagnostics())
				diagnostics.add(diagnostic(code, "diagnostic." + code.toLowerCase(Locale.ROOT),
						workspaceCreationFallback(code), workspaceCreationPath(code), null));
			return new CommandOutcome(result(command, "rejected", currentRevision(command.workspaceId()),
					JsonNull.INSTANCE, JsonNull.INSTANCE, diagnostics, JsonNull.INSTANCE, JsonNull.INSTANCE),
					List.of());
		}
		JsonObject payload = new JsonObject();
		payload.addProperty("workspaceFile", created.workspaceFile());
		payload.addProperty("generatorId", created.generatorId());
		payload.addProperty("modId", modId);
		Event event = event(command, coordinated.revision(), coordinated.value().sequence(), "workspace_created", payload);
		JsonObject data = payload.deepCopy();
		if (created.imported() != null) data.add("imported", created.imported().deepCopy());
		return new CommandOutcome(result(command, "committed", coordinated.revision(), JsonNull.INSTANCE,
				data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private static String workspaceCreationFallback(String code) {
		return switch (code) {
			case "UNSUPPORTED_GENERATOR" -> "The selected generator is not supported.";
			case "GENERATOR_RETIRED" -> "This Minecraft version is retired and no longer offered for new workspaces. Choose Minecraft 26.2 or 26.3; existing workspaces still open.";
			case "GENERATOR_NOT_INSTALLED" -> "The selected generator plugin is not installed.";
			case "PREVIEW_WORKSPACE_JAVA_UNSUPPORTED" -> "This preview requires its declared workspace Java release. Check the workspace environment before creating a directory.";
			case "MOD_NAME_INVALID" -> "The mod name is invalid.";
			case "MOD_ID_INVALID" -> "The mod ID is invalid.";
			case "PACKAGE_NAME_INVALID" -> "The Java package name is invalid.";
			case "WORKSPACE_FOLDER_REQUIRED" -> "A workspace folder is required.";
			case "WORKSPACE_FOLDER_OUTSIDE_ROOT" -> "The workspace folder must be an absolute child directory without path redirects.";
			case "WORKSPACE_FOLDER_NOT_EMPTY" -> "The workspace folder is not empty.";
			case "IMPORT_REQUIRES_DATA_PACK" -> "Only data pack workspaces can start from an imported ZIP.";
			case "IMPORT_ARCHIVE_UNREADABLE" -> "The import file is not a readable .zip archive.";
			case "IMPORT_ARCHIVE_NOT_DATA_PACK" -> "The ZIP is not a data pack: it needs pack.mcmeta at its top level and files under data/.";
			case "IMPORT_ARCHIVE_TOO_LARGE" -> "The ZIP exceeds the import limit of 20000 entries, 64 MiB per file or 256 MiB in total.";
			case "IMPORT_ARCHIVE_PATH_INVALID" -> "The ZIP contains an unsafe, duplicate or conflicting entry name.";
			default -> "The new workspace form is invalid: " + code + ".";
		};
	}

	private static String workspaceCreationPath(String code) {
		return switch (code) {
			case "UNSUPPORTED_GENERATOR", "GENERATOR_RETIRED", "GENERATOR_NOT_INSTALLED" -> "/generatorId";
			case "MOD_NAME_INVALID" -> "/modName";
			case "MOD_ID_INVALID" -> "/modId";
			case "PACKAGE_NAME_INVALID" -> "/packageName";
			case "WORKSPACE_FOLDER_REQUIRED", "WORKSPACE_FOLDER_OUTSIDE_ROOT", "WORKSPACE_FOLDER_NOT_EMPTY" ->
					"/workspaceFolderPath";
			case "IMPORT_REQUIRES_DATA_PACK", "IMPORT_ARCHIVE_UNREADABLE", "IMPORT_ARCHIVE_NOT_DATA_PACK",
					"IMPORT_ARCHIVE_TOO_LARGE", "IMPORT_ARCHIVE_PATH_INVALID" -> "/importArchivePath";
			default -> null;
		};
	}

	private CommandOutcome create(Command command, RequestContext context) {
		JsonObject payload = command.payload();
		List<Diagnostic> inputIssues = ElementInputPreflight.createPayload(payload);
		if (!inputIssues.isEmpty()) return failed(command, currentRevision(command.workspaceId()), inputIssues);
		String type;
		String name;
		JsonObject initialValues;
		try {
			type = requiredString(payload, "elementType");
			name = requiredString(payload, "name");
			initialValues = payload.getAsJsonObject("initialValues").deepCopy();
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		if (!ELEMENT_TYPES.contains(type) || !ELEMENT_NAME.matcher(name).matches())
			return failed(command, currentRevision(command.workspaceId()), diagnostic("MOD_ELEMENT_INVALID_IDENTITY",
					"diagnostic.mod_element_invalid_identity", "Element type or name is invalid.", "/name", null));
		JsonObject normalizedValues = defaultElementValues(type, name, initialValues);
		List<Diagnostic> missingValues = ElementInputPreflight.requiredValues(type, normalizedValues, null);
		if (!missingValues.isEmpty()) return failed(command, currentRevision(command.workspaceId()), missingValues);
		if (type.equals("block")) {
			for (String field : BlockFieldContract.merged(initialValues).keySet()) {
				if (!BlockFieldContract.DEFINITION_FIELDS.contains(field) && !BlockFieldContract.PRODUCT_FIELDS.contains(field))
					return failed(command, currentRevision(command.workspaceId()), blockFieldDiagnostic(null,
							new BlockFieldContract.Issue("FIELD_UNSUPPORTED", BlockFieldContract.path(initialValues, field),
									BlockFieldContract.unwritableReason(field,
											"This field is not writable through the structured block contract."))));
			}
		}
		Diagnostic validation = validateElementValues(null, type, normalizedValues);
		if (validation != null)
			return failed(command, currentRevision(command.workspaceId()), validation);
		if (type.equals("block") && !name.equals(BlockFieldContract.merged(normalizedValues).get("name").getAsString()))
			return failed(command, currentRevision(command.workspaceId()), blockFieldDiagnostic(null,
					new BlockFieldContract.Issue("FIELD_ALIAS_CONFLICT", "/name", "initialValues.name must match the element's internal name.")));
		JsonArray referenceRewrites;
		try {
			referenceRewrites = mutations.canonicalizeReferences(type, normalizedValues, null);
		} catch (ElementFieldException field) {
			return failed(command, currentRevision(command.workspaceId()), blockFieldDiagnostic(null,
					new BlockFieldContract.Issue(field.code(), field.path(), field.getMessage())));
		}
		RecoveryPoint recoveryPoint;
		try {
			recoveryPoint = automationRecoveryPoint(command, context);
		} catch (LocalHistoryException exception) {
			return automationRecoveryFailed(command, exception);
		}

		TransactionResult<Mutation> transaction = store.transact(command.workspaceId(), command.expectedRevision(), state -> {
			WorkspaceState before = state.copy();
			// The generator would store such an element but write no files for it.
			if (!availableElementTypes(state).contains(type))
				return Decision.abort(Mutation.rejected(diagnostic("GENERATOR_ELEMENT_TYPE_UNSUPPORTED",
						"diagnostic.generator_element_type_unsupported",
						"This workspace's generator cannot generate this element type.", "/elementType", null)));
			if (state.hasElementName(name))
				return Decision.abort(Mutation.rejected(diagnostic("MOD_ELEMENT_NAME_CONFLICT",
						"diagnostic.mod_element_name_conflict", "An element with this name already exists.", "/name", null)));
			UUID elementId = ids.get();
			if (type.equals("procedure")) ProcedureFieldContract.normalize(normalizedValues, elementId);
			String displayName = normalizedValues.has("displayName") ? normalizedValues.get("displayName").getAsString()
					: displayName(name);
			String validity = type.equals("procedure") && procedureIssues(PROCEDURES.read(normalizedValues, elementId))
					.stream().anyMatch(ProcedureIr.ValidationIssue::error) ? "invalid" : "valid";
			Element element = new Element(elementId, type, name, displayName, validity,
					type.equals("code") ? "manual" : "generated", clock.instant(),
					normalizedValues);
			state.addElement(element);
			Diagnostic persistenceFailure = persist(before, state, command, element);
			if (persistenceFailure != null)
				return Decision.abort(Mutation.rejected(persistenceFailure));
			return Decision.commit(Mutation.success(element, state.nextEventSequence(),
					referenceRewriteNotes(elementId, referenceRewrites)), List.of(elementPath(elementId)));
		});
		return mutationOutcome(command, context, transaction, "mod_element_created", recoveryPoint);
	}

	private CommandOutcome update(Command command, RequestContext context) {
		UUID elementId;
		JsonArray changes;
		try {
			elementId = UUID.fromString(requiredString(command.payload(), "elementId"));
			changes = command.payload().getAsJsonArray("changes").deepCopy();
			if (changes.isEmpty())
				throw new IllegalArgumentException("changes must not be empty");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		RecoveryPoint recoveryPoint;
		try {
			recoveryPoint = automationRecoveryPoint(command, context);
		} catch (LocalHistoryException exception) {
			return automationRecoveryFailed(command, exception);
		}

		TransactionResult<Mutation> transaction = store.transact(command.workspaceId(), command.expectedRevision(), state -> {
			WorkspaceState before = state.copy();
			Element existing = state.element(elementId);
			if (existing == null)
				return Decision.abort(Mutation.rejected(elementNotFound(elementId)));
			if (!ElementCoverageCatalog.isFirstParty(existing.type()))
				return Decision.abort(Mutation.rejected(diagnostic("ELEMENT_TYPE_OUTSIDE_FIRST_PARTY_SLICE",
						"diagnostic.element_type_outside_first_party_slice",
						"This element type is outside the supported Java catalog and cannot be updated in the new UI.",
						"/elementId", elementId)));
			if (existing.ownership().equals("manual") && !existing.type().equals("code"))
				return Decision.abort(Mutation.rejected(diagnostic("SOURCE_MANAGEMENT_DETACHED",
						"diagnostic.source_management_detached",
						"This element source is manually managed. Reattach it to the generator before editing structured fields.",
						elementPath(elementId) + "/ownership", elementId)));
			JsonObject values = existing.values().deepCopy();
			List<String> changedPaths = new ArrayList<>();
			try {
				for (JsonElement rawChange : changes) {
					JsonObject change = rawChange.getAsJsonObject();
					String pointer = requiredString(change, "path");
					JsonElement value = change.has("value") ? change.get("value") : JsonNull.INSTANCE;
					JsonPointerPatch.set(values, pointer, value);
					changedPaths.add(elementPath(elementId) + pointer);
				}
			} catch (RuntimeException exception) {
				return Decision.abort(Mutation.rejected(invalidPayload(exception.getMessage())));
			}
			if (existing.type().equals("function")) FunctionFieldContract.reconcileEditedAliases(values, changes);
			if (existing.type().equals("code")) CodeFieldContract.reconcileEditedAliases(values, changes);
			if (existing.type().equals("procedure")) ProcedureFieldContract.reconcileEditedAliases(values, changes);
			if (existing.type().equals("procedure")) {
				var preservation = ProcedureFieldContract.irEditIssue(existing.values(), changes);
				if (preservation != null) return Decision.abort(Mutation.rejected(blockFieldDiagnostic(elementId, preservation)));
			}
			SpecializedFieldContract.reconcileEditedAliases(existing.type(), values, changes);
			GenericFieldInputContract.reconcileEditedAliases(existing.type(), values, changes);
			Diagnostic validation = validateElementValues(elementId, existing.type(), values);
			if (existing.type().equals("block")) {
				BlockFieldContract.reconcileEditedAliases(values, changes);
				validation = validateElementValues(elementId, existing.type(), values);
				if (!Objects.equals(BlockFieldContract.merged(existing.values()).get("name"), BlockFieldContract.merged(values).get("name")))
					return Decision.abort(Mutation.rejected(blockFieldDiagnostic(elementId,
							new BlockFieldContract.Issue("FIELD_READ_ONLY", "/name", "Internal names cannot be changed through field edits."))));
			}
			if (existing.type().equals("block")) {
				JsonObject previousFields = BlockFieldContract.merged(existing.values());
				for (var entry : BlockFieldContract.merged(values).entrySet()) {
					String name = entry.getKey();
					if (BlockFieldContract.DEFINITION_FIELDS.contains(name) || BlockFieldContract.PRODUCT_FIELDS.contains(name)
							|| name.equals("configurationResolution") || entry.getValue().equals(previousFields.get(name))) continue;
					return Decision.abort(Mutation.rejected(blockFieldDiagnostic(elementId,
							new BlockFieldContract.Issue("FIELD_UNSUPPORTED", BlockFieldContract.path(values, name),
									BlockFieldContract.unwritableReason(name,
											"Unknown imported fields are preserved read-only.")))));
				}
			}
			if (validation != null)
				return Decision.abort(Mutation.rejected(validation));
			JsonArray referenceRewrites;
			try {
				referenceRewrites = mutations.canonicalizeReferences(existing.type(), values, existing.values());
			} catch (ElementFieldException field) {
				return Decision.abort(Mutation.rejected(blockFieldDiagnostic(elementId,
						new BlockFieldContract.Issue(field.code(), field.path(), field.getMessage()))));
			}
			if (existing.type().equals("procedure")) ProcedureFieldContract.normalize(values, elementId);
			String updatedDisplayName = values.has("displayName") && values.get("displayName").isJsonPrimitive()
					? values.get("displayName").getAsString() : existing.displayName();
			String validity = existing.type().equals("procedure") && !existing.ownership().equals("manual")
					&& procedureIssues(PROCEDURES.read(values, elementId)).stream().anyMatch(ProcedureIr.ValidationIssue::error) ? "invalid" : "valid";
			Element updated = new Element(existing.id(), existing.type(), existing.name(), updatedDisplayName,
					validity, existing.ownership(), clock.instant(), values);
			state.replaceElement(updated);
			Diagnostic persistenceFailure = persist(before, state, command, updated);
			if (persistenceFailure != null)
				return Decision.abort(Mutation.rejected(persistenceFailure));
			return Decision.commit(Mutation.success(updated, state.nextEventSequence(),
					referenceRewriteNotes(elementId, referenceRewrites)), changedPaths);
		});
		return mutationOutcome(command, context, transaction, "mod_element_updated", recoveryPoint);
	}

	private CommandOutcome setSourceManagement(Command command, RequestContext context) {
		UUID elementId;
		String mode;
		boolean userApproved;
		try {
			elementId = UUID.fromString(requiredString(command.payload(), "elementId"));
			mode = requiredString(command.payload(), "mode").trim().toLowerCase(Locale.ROOT);
			userApproved = command.payload().has("userApproved") && command.payload().get("userApproved").getAsBoolean();
			if (!Set.of("manual", "generated").contains(mode))
				throw new IllegalArgumentException("mode must be manual or generated");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		WorkspaceState current = store.read(command.workspaceId()).orElse(null);
		if (current == null) return failed(command, 0, workspaceNotFound());
		Element currentElement = current.element(elementId);
		if (currentElement == null) return failed(command, current.revision(), elementNotFound(elementId));
		if (currentElement.type().equals("code") && mode.equals("generated"))
			return failed(command, current.revision(), diagnostic("CODE_SOURCE_ALWAYS_MANUAL",
					"diagnostic.code_source_always_manual",
					"Code elements are manual source by definition and cannot be reattached to generated source management.",
					elementPath(elementId) + "/ownership", elementId));
		if (currentElement.ownership().equals(mode)) {
			JsonObject data = new JsonObject();
			data.addProperty("elementId", elementId.toString());
			data.addProperty("sourceManagement", mode);
			data.addProperty("changed", false);
			return new CommandOutcome(result(command, "committed", current.revision(), JsonNull.INSTANCE,
					data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of());
		}
		if (mode.equals("generated") && !userApproved)
			return failed(command, current.revision(), diagnostic("SOURCE_REATTACH_APPROVAL_REQUIRED",
					"diagnostic.source_reattach_approval_required",
					"Reattaching source management regenerates this element and may overwrite manual source edits. Explicit approval is required.",
					"/userApproved", elementId));

		RecoveryPoint recoveryPoint;
		try {
			recoveryPoint = sourceManagementRecoveryPoint(command, context, mode);
		} catch (LocalHistoryException exception) {
			return automationRecoveryFailed(command, exception);
		}
		TransactionResult<Mutation> transaction = store.transact(command.workspaceId(), command.expectedRevision(), state -> {
			WorkspaceState before = state.copy();
			Element existing = state.element(elementId);
			if (existing == null) return Decision.abort(Mutation.rejected(elementNotFound(elementId)));
			Element updated = new Element(existing.id(), existing.type(), existing.name(), existing.displayName(),
					existing.state(), mode, clock.instant(), existing.values());
			state.replaceElement(updated);
			Diagnostic persistenceFailure = persist(before, state, command, updated);
			if (persistenceFailure != null) return Decision.abort(Mutation.rejected(persistenceFailure));
			return Decision.commit(Mutation.success(updated, state.nextEventSequence()),
					List.of(elementPath(elementId) + "/ownership"));
		});
		return mutationOutcome(command, context, transaction, "mod_element_source_management_changed", recoveryPoint);
	}

	private RecoveryPoint sourceManagementRecoveryPoint(Command command, RequestContext context, String mode)
			throws LocalHistoryException {
		RecoveryPoint automated = automationRecoveryPoint(command, context);
		if (automated != null || history == null) return automated;
		WorkspaceState current = store.read(command.workspaceId()).orElse(null);
		if (current == null || current.revision() != command.expectedRevision()) return null;
		String taskId = command.payload().has("clientMutationId")
				? command.payload().get("clientMutationId").getAsString() : command.requestId().toString();
		return history.createRecoveryPoint(new RecoveryPointRequest(
				mode.equals("manual") ? "Before source takeover" : "Before source reattach", context.actor(), taskId,
				RecoveryPointSource.MANUAL));
	}

	private CommandOutcome updateProcedure(Command command, RequestContext context) {
		UUID elementId;
		JsonArray edits;
		try {
			elementId = UUID.fromString(requiredString(command.payload(), "elementId"));
			edits = command.payload().getAsJsonArray("edits").deepCopy();
			if (edits.isEmpty()) throw new IllegalArgumentException("edits must not be empty");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		RecoveryPoint recoveryPoint;
		try {
			recoveryPoint = procedureRecoveryPoint(command, context, edits.size());
		} catch (LocalHistoryException exception) {
			return automationRecoveryFailed(command, exception);
		}

		TransactionResult<Mutation> transaction = store.transact(command.workspaceId(), command.expectedRevision(), state -> {
			WorkspaceState before = state.copy();
			Element existing = state.element(elementId);
			if (existing == null) return Decision.abort(Mutation.rejected(elementNotFound(elementId)));
			if (!existing.type().equals("procedure"))
				return Decision.abort(Mutation.rejected(diagnostic("PROCEDURE_ELEMENT_REQUIRED",
						"diagnostic.procedure_element_required", "The requested element is not a Procedure.",
						"/elementId", elementId)));
			if (existing.ownership().equals("manual"))
				return Decision.abort(Mutation.rejected(diagnostic("SOURCE_MANAGEMENT_DETACHED",
						"diagnostic.source_management_detached",
						"This Procedure source is manually managed. Reattach it before editing the generated Procedure graph.",
						elementPath(elementId) + "/ownership", elementId)));
			ProcedureIr candidate;
			var preservation = ProcedureFieldContract.structuredEditIssue(existing.values());
			if (preservation != null) return Decision.abort(Mutation.rejected(blockFieldDiagnostic(elementId, preservation)));
			try {
				candidate = PROCEDURES.applyEdits(PROCEDURES.read(existing.values(), elementId), edits);
			} catch (RuntimeException exception) {
				return Decision.abort(Mutation.rejected(invalidPayload(exception.getMessage())));
			}
			List<ProcedureIr.ValidationIssue> issues = procedureIssues(candidate);
			JsonObject values = existing.values().deepCopy();
			values.add("procedureIr", PROCEDURES.toJson(candidate));
			values.addProperty("procedurexml", PROCEDURES.toBlocklyXml(candidate));
			ProcedureFieldContract.refreshAliases(values);
			Element updated = new Element(existing.id(), existing.type(), existing.name(), existing.displayName(),
					issues.stream().anyMatch(ProcedureIr.ValidationIssue::error) ? "invalid" : "valid",
					existing.ownership(), clock.instant(), values);
			state.replaceElement(updated);
			Diagnostic persistenceFailure = persist(before, state, command, updated);
			if (persistenceFailure != null) return Decision.abort(Mutation.rejected(persistenceFailure));
			return Decision.commit(Mutation.success(updated, state.nextEventSequence()),
					List.of(elementPath(elementId) + "/procedureIr", elementPath(elementId) + "/procedurexml"));
		});
		return mutationOutcome(command, context, transaction, "procedure_updated", recoveryPoint);
	}

	private RecoveryPoint procedureRecoveryPoint(Command command, RequestContext context, int editCount)
			throws LocalHistoryException {
		RecoveryPoint automated = automationRecoveryPoint(command, context);
		if (automated != null || history == null || editCount < 10) return automated;
		WorkspaceState current = store.read(command.workspaceId()).orElse(null);
		if (current == null || current.revision() != command.expectedRevision()) return null;
		String taskId = command.payload().has("clientMutationId")
				? command.payload().get("clientMutationId").getAsString() : command.requestId().toString();
		return history.createRecoveryPoint(new RecoveryPointRequest("Before large Procedure edit", context.actor(), taskId,
				RecoveryPointSource.PROCEDURE));
	}

	private CommandOutcome delete(Command command, RequestContext context) {
		UUID elementId;
		try {
			elementId = UUID.fromString(requiredString(command.payload(), "elementId"));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		RecoveryPoint recoveryPoint;
		try {
			recoveryPoint = automationRecoveryPoint(command, context);
		} catch (LocalHistoryException exception) {
			return automationRecoveryFailed(command, exception);
		}

		TransactionResult<Mutation> transaction = store.transact(command.workspaceId(), command.expectedRevision(), state -> {
			WorkspaceState before = state.copy();
			Element removed = state.removeElement(elementId);
			if (removed == null)
				return Decision.abort(Mutation.rejected(elementNotFound(elementId)));
			List<Diagnostic> dangling = danglingProcedureReferences(before, removed);
			Diagnostic persistenceFailure = persist(before, state, command, removed);
			if (persistenceFailure != null)
				return Decision.abort(Mutation.rejected(persistenceFailure));
			return Decision.commit(Mutation.success(removed, state.nextEventSequence(), dangling),
					List.of(elementPath(elementId)));
		});
		return deleteOutcome(command, context, transaction, recoveryPoint);
	}

	private RecoveryPoint automationRecoveryPoint(Command command, RequestContext context)
			throws LocalHistoryException {
		if (context.actor() != UiCore.Actor.MCP || history == null) return null;
		WorkspaceState current = store.read(command.workspaceId()).orElse(null);
		if (current == null || current.revision() != command.expectedRevision()) return null;
		String taskId = command.payload().has("clientMutationId")
				? command.payload().get("clientMutationId").getAsString() : command.requestId().toString();
		return history.createRecoveryPoint(new RecoveryPointRequest(
				"Before MCP " + command.operation().name().toLowerCase(Locale.ROOT), context.actor(), taskId,
				RecoveryPointSource.AUTOMATION));
	}

	private CommandOutcome automationRecoveryFailed(Command command, Throwable cause) {
		return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command, "RECOVERY_POINT_FAILED",
				"diagnostic.recovery_point_failed",
				"The required recovery point could not be created; the workspace was not changed.", null, null, cause));
	}

	private Diagnostic persist(WorkspaceState before, WorkspaceState after, Command command, Element element) {
		try {
			mutations.persist(before, after, command.operation(), element);
			return null;
		} catch (ElementFieldException field) {
			return blockFieldDiagnostic(element.id(), new BlockFieldContract.Issue(field.code(), field.path(), field.getMessage()));
		} catch (WorkspaceSourceConflictException conflict) {
			JsonObject args = new JsonObject();
			args.addProperty("workspacePath", conflict.workspacePath());
			args.addProperty("expectedFingerprint", conflict.expectedFingerprint());
			args.addProperty("actualFingerprint", conflict.actualFingerprint());
			return diagnostic("SOURCE_CONTENT_CONFLICT", "diagnostic.source_content_conflict",
					"The source file changed outside Copperbench after this edit was based on it. Reload the source and retry.",
					args, elementPath(element.id()) + conflict.fieldPath(), element.id());
		} catch (Exception exception) {
			return failureDiagnostic(command, "WORKSPACE_PERSISTENCE_FAILED", "diagnostic.workspace_persistence_failed",
					"The workspace change could not be stored and was rolled back.", null, null, exception);
		}
	}

	private CommandOutcome startTask(Command command) {
		TransactionResult<TaskMutation> check;
		try {
			check = store.coordinate(command.workspaceId(), command.expectedRevision(), state ->
					new TaskMutation(tasks.start(command.workspaceId(), command.operation(), command.payload()),
							state.nextEventSequence()));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command, "TASK_START_FAILED",
					"diagnostic.task_start_failed", "The requested task could not be started.", null, null, exception));
		}
		CommandOutcome rejected = checkFailure(command, check);
		if (rejected != null)
			return rejected;
		JsonObject task = check.value().task();
		JsonObject eventPayload = new JsonObject();
		eventPayload.add("task", task.deepCopy());
		Event event = event(command, check.revision(), check.value().sequence(), "task_started", eventPayload);
		CommandResult result = result(command, "accepted", check.revision(), task, JsonNull.INSTANCE, List.of(),
				JsonNull.INSTANCE, JsonNull.INSTANCE);
		return new CommandOutcome(result, List.of(event));
	}

	private CommandOutcome cancelTask(Command command) {
		return cancelTask(command, false);
	}

	private CommandOutcome cancelTask(Command command, boolean publishEvents) {
		UUID taskId;
		try {
			taskId = UUID.fromString(requiredString(command.payload(), "taskId"));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		var check = store.coordinate(command.workspaceId(), command.expectedRevision(), state -> true);
		CommandOutcome rejected = checkFailure(command, check);
		if (rejected != null) return rejected;
		try {
			JsonObject task = tasks.cancel(command.workspaceId(), taskId).orElse(null);
			if (task == null)
				return failed(command, check.revision(), diagnostic("TASK_NOT_FOUND", "diagnostic.task_not_found",
						"The requested task does not exist.", "/taskId", null));
			// Content may advance while process cleanup runs. Observe its current revision atomically.
			JsonObject eventPayload = new JsonObject();
			eventPayload.add("task", task.deepCopy());
			AtomicReference<Event> completed = new AtomicReference<>();
			var observation = store.nextEventSequence(command.workspaceId(), (revision, sequence) -> {
				Event event = event(command, revision, sequence, "task_completed", eventPayload);
				completed.set(event);
				if (publishEvents) publishRetainedEvent(event);
			});
			rejected = checkFailure(command, observation);
			if (rejected != null) return rejected;
			return new CommandOutcome(result(command, "cancelled", observation.revision(), task, JsonNull.INSTANCE,
					List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(completed.get()));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command, "TASK_CANCEL_FAILED",
					"diagnostic.task_cancel_failed", "The requested task could not be cancelled.", "/taskId", null,
					exception));
		}
	}

	private CommandOutcome createLocalTemplate(Command command, RequestContext context) {
		Path root = workspaceRoot(command.workspaceId());
		if (root == null)
			return failed(command, currentRevision(command.workspaceId()), diagnostic("WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.workspace_root_unavailable", "The workspace root is not available.", null, null));
		try {
			TransactionResult<TemplateCreation> coordinated = store.coordinate(command.workspaceId(),
					command.expectedRevision(), state -> {
				JsonObject metadata = localTemplates.create(state, root, command.payload(), references.projection(state, ""));
				return new TemplateCreation(metadata, state.nextEventSequence());
			});
			CommandOutcome conflict = checkFailure(command, coordinated);
			if (conflict != null) return conflict;
			JsonObject data = coordinated.value().metadata().deepCopy();
			data.addProperty("complete", true);
			Event event = event(command, coordinated.revision(), coordinated.value().sequence(),
					"local_template_created", data.deepCopy());
			return new CommandOutcome(result(command, "committed", coordinated.revision(), JsonNull.INSTANCE,
					data, List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"LOCAL_TEMPLATE_CREATE_FAILED", "diagnostic.local_template_create_failed",
					"The local reusable template could not be created.", null, null, exception));
		}
	}

	private QueryResult previewLocalTemplateInstantiation(Query query, WorkspaceState state, RequestContext context) {
		try {
			String templateName = requiredString(query.payload(), "templateName");
			LocalWorkspaceTemplateService.PreparedInstantiation prepared =
					localTemplates.prepareInstantiation(templateName, state, ids);
			return plans.planPrepared(query, context, prepared.operations(), prepared.artifacts(), prepared.metadata());
		} catch (IllegalArgumentException exception) {
			String message = exception.getMessage() == null ? "Local template is invalid." : exception.getMessage();
			String code = message.startsWith("Template generator mismatch")
					? "LOCAL_TEMPLATE_GENERATOR_MISMATCH" : "LOCAL_TEMPLATE_INVALID";
			String key = code.equals("LOCAL_TEMPLATE_GENERATOR_MISMATCH")
					? "diagnostic.local_template_generator_mismatch" : "diagnostic.local_template_invalid";
			return queryFailure(query, state.revision(), diagnostic(code, key, message, null, null));
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query, "LOCAL_TEMPLATE_PREVIEW_FAILED",
					"diagnostic.local_template_preview_failed", "The local template could not be previewed.",
					null, null, exception));
		}
	}

	private record TemplateCreation(JsonObject metadata, long sequence) {
		private TemplateCreation {
			metadata = metadata.deepCopy();
		}
		@Override public JsonObject metadata() { return metadata.deepCopy(); }
	}

	private CommandOutcome createRecoveryPoint(Command command, RequestContext context) {
		if (history == null)
			return failed(command, currentRevision(command.workspaceId()), historyUnavailable());
		String label;
		try {
			label = requiredString(command.payload(), "label");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		TransactionResult<Long> coordinated;
		try {
			coordinated = store.coordinate(command.workspaceId(), command.expectedRevision(),
					state -> state.nextEventSequence());
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"RECOVERY_POINT_FAILED", "diagnostic.recovery_point_failed",
					"The recovery point could not be created.", null, null, exception));
		}
		CommandOutcome conflict = checkFailure(command, coordinated);
		if (conflict != null)
			return conflict;
		RecoveryPoint point;
		try {
			point = history.createRecoveryPoint(new RecoveryPointRequest(label, context.actor(), ""));
		} catch (LocalHistoryException | RuntimeException exception) {
			return failed(command, coordinated.revision(), failureDiagnostic(command, "RECOVERY_POINT_FAILED",
					"diagnostic.recovery_point_failed", "The recovery point could not be created.", null, null,
					exception));
		}
		JsonObject payload = new JsonObject();
		payload.add("recoveryPoint", recoveryPoint(point));
		Event event = event(command, coordinated.revision(), coordinated.value(), "recovery_point_created", payload);
		CommandResult result = new CommandResult("command_result", UiCore.SCHEMA_VERSION, command.requestId(),
				command.workspaceId(), command.operation(), "committed", coordinated.revision(), point.id(),
				JsonNull.INSTANCE, payload.deepCopy(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE);
		return new CommandOutcome(result, List.of(event));
	}

	private CommandOutcome restoreRecoveryPoint(Command command, RequestContext context) {
		if (history == null || reloader == null)
			return failed(command, currentRevision(command.workspaceId()), historyUnavailable());
		String pointId;
		try {
			pointId = requiredString(command.payload(), "recoveryPointId");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		if (!approved(command, context)) {
			JsonObject denial = new JsonObject();
			denial.addProperty("currentProfile", wire(context.permission()));
			denial.addProperty("requiredProfile", wire(context.permission()));
			denial.addProperty("approvalRequired", true);
			denial.addProperty("protectedOperation", true);
			Diagnostic diagnostic = diagnostic("USER_APPROVAL_REQUIRED", "diagnostic.user_approval_required",
					"Restoring a recovery point is a protected operation and requires explicit user confirmation.",
					null, null);
			return new CommandOutcome(result(command, "rejected", currentRevision(command.workspaceId()),
					JsonNull.INSTANCE, JsonNull.INSTANCE, List.of(diagnostic), JsonNull.INSTANCE, denial), List.of());
		}
		TransactionResult<RevisionedWorkspaceStore.Replacement> transaction;
		AtomicReference<List<Diagnostic>> restoreDiagnostics = new AtomicReference<>(List.of());
		try {
			transaction = store.restore(command.workspaceId(), command.expectedRevision(), newRevision -> {
				RecoveryPoint safetyPoint = history.createRecoveryPoint(new RecoveryPointRequest(
						"Before restoring " + pointId, context.actor(), "", RecoveryPointSource.RESTORE_SAFETY));
				boolean restoreStarted = false;
				try {
					restoreStarted = true;
					RestoreResult restored = history.restore(pointId);
					WorkspaceState reloaded = reloader.reload(command.workspaceId());
					restoreDiagnostics.set(validateRestoredState(reloaded));
					mutations.persistRestoredRevision(reloaded, newRevision);
					return new RevisionedWorkspaceStore.Restoration(reloaded, restored.changedPaths());
				} catch (Exception exception) {
					if (restoreStarted) {
						try {
							history.restore(safetyPoint.id());
							WorkspaceState rolledBack = reloader.reload(command.workspaceId());
							mutations.persistRestoredRevision(rolledBack, command.expectedRevision());
						} catch (Exception rollbackFailure) {
							exception.addSuppressed(rollbackFailure);
						}
					}
					throw exception;
				}
			});
		} catch (Exception exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"RECOVERY_POINT_RESTORE_FAILED", "diagnostic.recovery_point_restore_failed",
					"The workspace could not be restored.", null, null, exception));
		}
		CommandOutcome conflict = checkFailure(command, transaction);
		if (conflict != null)
			return conflict;
		JsonObject payload = new JsonObject();
		payload.addProperty("recoveryPointId", pointId);
		payload.addProperty("actor", wire(context.actor()));
		JsonArray paths = new JsonArray();
		transaction.value().changedPaths().forEach(paths::add);
		payload.add("changedPaths", paths);
		Event event = event(command, transaction.revision(), transaction.value().sequence(), "workspace_restored",
				payload);
		CommandResult result = new CommandResult("command_result", UiCore.SCHEMA_VERSION, command.requestId(),
				command.workspaceId(), command.operation(), "committed", transaction.revision(), pointId,
				JsonNull.INSTANCE, payload.deepCopy(), restoreDiagnostics.get(), JsonNull.INSTANCE, JsonNull.INSTANCE);
		return new CommandOutcome(result, List.of(event));
	}

	private List<Diagnostic> validateRestoredState(WorkspaceState restored) {
		LinkedHashMap<String, Diagnostic> diagnostics = new LinkedHashMap<>();
		Set<UUID> invalidElements = new LinkedHashSet<>();
		for (Element element : restored.elements()) {
			Diagnostic diagnostic = validateElementValues(element.id(), element.type(), element.values());
			if (diagnostic == null) continue;
			addRestoreDiagnostic(diagnostics, diagnostic);
			invalidElements.add(element.id());
		}
		JsonObject referenceProjection = references.projection(restored, "");
		for (JsonElement raw : referenceProjection.getAsJsonArray("diagnostics")) {
			Diagnostic diagnostic = GSON.fromJson(raw, Diagnostic.class);
			addRestoreDiagnostic(diagnostics, diagnostic);
			if (diagnostic.elementId() != null) invalidElements.add(diagnostic.elementId());
		}
		for (UUID elementId : invalidElements) {
			Element element = restored.element(elementId);
			if (element == null || element.state().equals("invalid")) continue;
			restored.replaceElement(new Element(element.id(), element.type(), element.name(), element.displayName(),
					"invalid", element.ownership(), element.updatedAt(), element.values()));
		}
		return List.copyOf(diagnostics.values());
	}

	private static void addRestoreDiagnostic(Map<String, Diagnostic> diagnostics, Diagnostic diagnostic) {
		String key = diagnostic.code() + "\n" + String.valueOf(diagnostic.path()) + "\n"
				+ String.valueOf(diagnostic.elementId());
		diagnostics.putIfAbsent(key, diagnostic);
	}

	private CommandOutcome executeLoaderMigration(Command command, RequestContext context) {
		if (!approved(command, context))
			return approvalRequired(command, context, "Migrating a loader creates a workspace copy and requires confirmation.");
		String targetGeneratorId;
		String outputName;
		try {
			targetGeneratorId = requiredString(command.payload(), "targetGeneratorId");
			outputName = requiredString(command.payload(), "outputName");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		WorkspaceState source = store.read(command.workspaceId()).orElse(null);
		if (source == null)
			return failed(command, 0, workspaceNotFound());
		Path sourceRoot = workspaceRoot(command.workspaceId());
		Path targetRoot;
		try {
			targetRoot = siblingOutput(command.workspaceId(), outputName);
		} catch (RuntimeException exception) {
			return failed(command, source.revision(), failureDiagnostic(command, "WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.workspace_root_unavailable", "The workspace root is not available.", null, null,
					exception));
		}
		try {
			TransactionResult<Long> coordinated = store.coordinate(command.workspaceId(), command.expectedRevision(),
					WorkspaceState::nextEventSequence);
			CommandOutcome conflict = checkFailure(command, coordinated);
			if (conflict != null)
				return conflict;
			MigrationReport report = migrations.execute(source, targetGeneratorId, sourceRoot, targetRoot);
			LoaderMigrationRebuildService.RebuildResult rebuild = null;
			if (report.complete() && report.targetDirectory() != null)
				rebuild = rebuilds.rebuild(source, targetGeneratorId, targetRoot);
			return copyOutcome(command, coordinated.revision(), coordinated.value(), "loader_migration_executed",
					report, rebuild);
		} catch (Exception exception) {
			return failed(command, source.revision(), failureDiagnostic(command, "LOADER_MIGRATION_FAILED",
					"diagnostic.loader_migration_failed",
					"The loader migration could not create a target copy.", null, null, exception));
		}
	}

	private CommandOutcome importUpstreamWorkspace(Command command, RequestContext context) {
		if (context.permission() != PermissionProfile.FULL_ACCESS)
			return denied(command, context.permission(), PermissionProfile.FULL_ACCESS);
		if (!approved(command, context))
			return approvalRequired(command, context, "Importing an upstream workspace copies it and requires confirmation.");
		String sourcePath;
		String outputName;
		try {
			sourcePath = requiredString(command.payload(), "sourceWorkspacePath");
			outputName = requiredString(command.payload(), "outputName");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		Path targetRoot;
		try {
			targetRoot = siblingOutput(command.workspaceId(), outputName);
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"WORKSPACE_ROOT_UNAVAILABLE", "diagnostic.workspace_root_unavailable",
					"The workspace root is not available.", null, null, exception));
		}
		try {
			TransactionResult<Long> coordinated = store.coordinate(command.workspaceId(), command.expectedRevision(),
					WorkspaceState::nextEventSequence);
			CommandOutcome conflict = checkFailure(command, coordinated);
			if (conflict != null)
				return conflict;
			MigrationReport report = imports.execute(Path.of(sourcePath), targetRoot);
			return copyOutcome(command, coordinated.revision(), coordinated.value(), "upstream_workspace_imported",
					report);
		} catch (Exception exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"UPSTREAM_IMPORT_FAILED",
					"diagnostic.upstream_import_failed",
					"The upstream workspace could not be copied.", null, null, exception));
		}
	}

	private CommandOutcome createPublishBatch(Command command, RequestContext context) {
		String name;
		String sourceDirectory;
		String output;
		try {
			name = requiredString(command.payload(), "name");
			sourceDirectory = requiredString(command.payload(), "sourceDirectory");
			output = requiredString(command.payload(), "output");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		try {
			TransactionResult<Long> coordinated = store.coordinate(command.workspaceId(), command.expectedRevision(),
					WorkspaceState::nextEventSequence);
			CommandOutcome conflict = checkFailure(command, coordinated);
			if (conflict != null)
				return conflict;
			AssetPublishBatchService.PublishBatch batch = publishBatches(command.workspaceId())
					.create(name, sourceDirectory, output, context.actor(), command.requestId().toString());
			JsonObject payload = new JsonObject();
			payload.addProperty("complete", true);
			payload.add("batch", batch.toJson());
			Event event = event(command, coordinated.revision(), coordinated.value(), "publish_batch_created", payload);
			return new CommandOutcome(result(command, "committed", coordinated.revision(), JsonNull.INSTANCE,
					payload.deepCopy(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
		} catch (AssetPathViolationException | LocalHistoryException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"PUBLISH_BATCH_FAILED", "diagnostic.publish_batch_failed",
					"The publish batch could not be created.", null, null, exception));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.workspace_root_unavailable", "The workspace root is not available for asset export.",
					null, null, exception));
		}
	}

	private CommandOutcome prepareResourcePackClient(Command command, RequestContext context) {
		String sourceDirectory;
		String zipFileName;
		try {
			sourceDirectory = requiredString(command.payload(), "sourceDirectory");
			zipFileName = requiredString(command.payload(), "zipFileName");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		try {
			TransactionResult<Long> coordinated = store.coordinate(command.workspaceId(), command.expectedRevision(),
					WorkspaceState::nextEventSequence);
			CommandOutcome conflict = checkFailure(command, coordinated);
			if (conflict != null)
				return conflict;
			var preparation = resourcePackClient(command.workspaceId()).prepare(sourceDirectory, zipFileName);
			JsonObject payload = preparation.toJson();
			payload.addProperty("complete", true);
			Event event = event(command, coordinated.revision(), coordinated.value(), "resource_pack_client_prepared",
					payload);
			return new CommandOutcome(result(command, "committed", coordinated.revision(), JsonNull.INSTANCE,
					payload.deepCopy(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
		} catch (AssetPathViolationException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"RESOURCE_PACK_CLIENT_FAILED", "diagnostic.resource_pack_client_failed",
					"The resource pack test client could not be prepared.", null, null, exception));
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), failureDiagnostic(command,
					"WORKSPACE_ROOT_UNAVAILABLE",
					"diagnostic.workspace_root_unavailable", "The workspace root is not available for resource packs.",
					null, null, exception));
		}
	}

	private QueryResult previewLoaderMigration(Query query, WorkspaceState state) {
		try {
			String targetGeneratorId = requiredString(query.payload(), "targetGeneratorId");
			return querySuccess(query, state.revision(), migrations.preview(state, targetGeneratorId).toJson());
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
	}

	private QueryResult previewUpstreamImport(Query query, WorkspaceState state) {
		try {
			String sourcePath = requiredString(query.payload(), "sourceWorkspacePath");
			return querySuccess(query, state.revision(), imports.preview(Path.of(sourcePath)).toJson());
		} catch (Exception exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query, "UPSTREAM_IMPORT_FAILED",
					"diagnostic.upstream_import_failed",
					"The upstream workspace could not be read.", "/sourceWorkspacePath", null, exception));
		}
	}

	private QueryResult listPublishBatches(Query query, WorkspaceState state) {
		try {
			List<AssetPublishBatchService.PublishBatch> batches = publishBatches(state.id()).list();
			JsonObject payload = query.payload();
			if (!cursorListRequested(payload)) {
				JsonObject projection = new JsonObject();
				JsonArray items = new JsonArray();
				batches.forEach(batch -> items.add(batch.toJson()));
				projection.add("items", items);
				return querySuccess(query, state.revision(), projection);
			}

			int limit = listLimit(payload);
			String sort = optionalString(payload, "sort");
			if (sort == null || sort.isBlank()) sort = "-createdAt";
			JsonObject filter = payload.has("filter") && payload.get("filter").isJsonObject()
					? payload.getAsJsonObject("filter") : null;
			String search = filter != null && filter.has("search")
					? requiredString(filter, "search").toLowerCase(Locale.ROOT) : "";
			Set<String> fields = listFields(payload, Set.of("id", "name", "sourceDirectory", "outputPath", "sha256",
					"assetCount", "createdAt", "assets"), "publish batch");
			Comparator<AssetPublishBatchService.PublishBatch> comparator = publishBatchComparator(sort);
			List<AssetPublishBatchService.PublishBatch> filtered = batches.stream()
					.filter(batch -> search.isBlank() || batch.name().toLowerCase(Locale.ROOT).contains(search)
							|| batch.sourceDirectory().toLowerCase(Locale.ROOT).contains(search)
							|| batch.outputPath().toLowerCase(Locale.ROOT).contains(search))
					.sorted(comparator).toList();
			String dataset = batches.stream().map(batch -> batch.id().toString()).sorted()
					.reduce((left, right) -> left + "," + right).orElse("");
			String signature = "publish-batches|" + dataset + "|" + search + "|" + sort + "|"
					+ listFieldSignature(fields) + "|" + limit;
			int from = listCursorOffset(payload, state.revision(), signature, filtered.size());
			int to = Math.min(from + limit, filtered.size());
			JsonArray items = new JsonArray();
			filtered.subList(from, to).forEach(batch -> items.add(projectListFields(batch.toJson(), fields)));
			JsonObject projection = cursorListProjection(items, filtered.size(), limit, state.revision(), to, signature);
			return querySuccess(query, state.revision(), projection);
		} catch (ListCursorException exception) {
			throw exception;
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query, "PUBLISH_BATCH_FAILED",
					"diagnostic.publish_batch_failed", "Publish batches could not be listed.", null, null, exception));
		}
	}

	private JsonObject newWorkspaceGenerators() {
		return workspaceCreation.toProjection();
	}

	private JsonObject versionTracks(WorkspaceState state) {
		JsonObject projection = tracks.toProjection();
		JsonObject current = state.generator().deepCopy();
		String generatorId = current.has("id") && current.get("id").isJsonPrimitive()
				? current.get("id").getAsString() : "";
		var decision = tracks.decision(generatorId);
		JsonObject overlay = new JsonObject();
		overlay.add("generator", current);
		overlay.addProperty("status", decision.status().name().toLowerCase(Locale.ROOT));
		overlay.addProperty("reasonCode", decision.reasonCode());
		overlay.addProperty("generatable", decision.generatable());
		projection.add("currentWorkspace", overlay);
		return projection;
	}

	private CommandOutcome copyOutcome(Command command, long revision, long sequence, String eventName,
			MigrationReport report) {
		return copyOutcome(command, revision, sequence, eventName, report, null);
	}

	private CommandOutcome copyOutcome(Command command, long revision, long sequence, String eventName,
			MigrationReport report, LoaderMigrationRebuildService.RebuildResult rebuild) {
		JsonObject payload = report.toJson();
		if (rebuild != null)
			payload.add("rebuild", rebuild.toJson());
		Event event = event(command, revision, sequence, eventName, payload);
		String status = report.complete() ? "committed" : "rejected";
		List<Diagnostic> diagnostics = new ArrayList<>();
		for (MigrationItem item : report.items()) {
			if (item.disposition() != Disposition.SUPPORTED)
				diagnostics.add(migrationDiagnostic(item));
		}
		if (!report.complete())
			diagnostics.add(diagnostic("MIGRATION_INCOMPLETE", "diagnostic.migration_incomplete",
					"The copy was created or previewed but is not a complete supported migration.", null, null));
		if (rebuild != null && "failed".equals(rebuild.status()))
			diagnostics.add(migrationRebuildDiagnostic(command, rebuild));
		if (!report.complete() && report.targetDirectory() == null)
			return new CommandOutcome(result(command, status, revision, JsonNull.INSTANCE, payload, diagnostics,
					JsonNull.INSTANCE, JsonNull.INSTANCE), List.of());
		return new CommandOutcome(result(command, "committed", revision, JsonNull.INSTANCE, payload, diagnostics,
				JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private Diagnostic migrationDiagnostic(MigrationItem item) {
		UUID elementId = migrationElementId(item.path());
		JsonObject args = new JsonObject();
		args.addProperty("name", item.name());
		args.addProperty("type", item.type());
		args.addProperty("disposition", item.disposition().name().toLowerCase(Locale.ROOT));
		args.addProperty("reasonCode", item.reasonCode());
		args.addProperty("nextStep", item.nextStep());
		UiCore.Severity severity = switch (item.disposition()) {
			case BLOCKED, LOST -> UiCore.Severity.ERROR;
			case MANUAL, SUBSTITUTE -> UiCore.Severity.WARNING;
			case SUPPORTED -> UiCore.Severity.INFO;
		};
		List<ActionHint> actions = migrationLocationActions(item.path(), elementId);
		return new Diagnostic(item.reasonCode(), severity,
				LocalizedText.of("diagnostic.migration_item_review",
						"{name} requires migration review: {nextStep}", args), item.path(), elementId, true, actions);
	}

	private Diagnostic migrationRebuildDiagnostic(Command command,
			LoaderMigrationRebuildService.RebuildResult rebuild) {
		if (rebuild.path() != null || rebuild.elementId() != null) {
			JsonObject args = new JsonObject();
			args.addProperty("message", rebuild.message());
			return new Diagnostic(rebuild.reasonCode(), UiCore.Severity.ERROR,
					LocalizedText.of("diagnostic." + rebuild.reasonCode().toLowerCase(Locale.ROOT), rebuild.message(), args),
					rebuild.path(), rebuild.elementId(), true,
					generatorValidationLocationActions(rebuild.path(), rebuild.elementId()));
		}
		Throwable cause = rebuild.cause() != null ? rebuild.cause()
				: new IllegalStateException(rebuild.reasonCode() + ": " + rebuild.message());
		return failureDiagnostic(command, "MIGRATION_REBUILD_FAILED",
				"diagnostic.migration_rebuild_failed",
				"The migration target copy was created, but it could not be rebuilt.", null, null, cause);
	}

	private List<ActionHint> generatorValidationLocationActions(String path, UUID elementId) {
		if (elementId == null) return List.of();
		ActionHint procedureAction = procedureLocationAction(path, elementId);
		if (procedureAction != null) return List.of(procedureAction);
		String base = elementPath(elementId);
		if (path == null || !path.startsWith(base + "/"))
			return List.of(new ActionHint("locate_element", LocalizedText.of("action.open_element", "Open element"),
					"open_field", null));
		String fieldTarget = path.substring(base.length());
		if (fieldTarget.startsWith("/values/")) fieldTarget = fieldTarget.substring("/values".length());
		return List.of(new ActionHint("locate_generator_field",
				LocalizedText.of("action.open_field", "Locate invalid field"), "open_field", fieldTarget));
	}

	private ActionHint procedureLocationAction(String path, UUID elementId) {
		if (path == null) return null;
		String prefix = elementPath(elementId) + "/procedureIr/nodes/";
		if (!path.startsWith(prefix)) return null;
		String tail = path.substring(prefix.length());
		int portSeparator = tail.indexOf("/ports/");
		String nodeId = portSeparator >= 0 ? tail.substring(0, portSeparator) : tail;
		try {
			UUID.fromString(nodeId);
		} catch (IllegalArgumentException exception) {
			return null;
		}
		JsonObject payload = new JsonObject();
		payload.addProperty("nodeId", nodeId);
		if (portSeparator >= 0) {
			String port = tail.substring(portSeparator + "/ports/".length());
			if (!port.isBlank() && !port.contains("/")) payload.addProperty("port", port);
		}
		return new ActionHint("open_procedure_node", LocalizedText.of("action.open_procedure_node", "Locate node"),
				"open_procedure_node", nodeId, payload);
	}

	private UUID migrationElementId(String path) {
		if (path == null || !path.startsWith("/elements/")) return null;
		String suffix = path.substring("/elements/".length());
		int slash = suffix.indexOf('/');
		String candidate = slash < 0 ? suffix : suffix.substring(0, slash);
		try {
			return UUID.fromString(candidate);
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}

	private List<ActionHint> migrationLocationActions(String path, UUID elementId) {
		if (elementId == null) return List.of();
		String elementPath = elementPath(elementId);
		if (path.equals(elementPath))
			return List.of(new ActionHint("open_migration_element",
					LocalizedText.of("action.open_element", "Open element"), "open_field", null));
		return fieldLocationActions(path, elementId);
	}

	private CommandOutcome approvalRequired(Command command, RequestContext context, String fallback) {
		JsonObject denial = new JsonObject();
		denial.addProperty("currentProfile", wire(context.permission()));
		denial.addProperty("requiredProfile", wire(context.permission()));
		denial.addProperty("approvalRequired", true);
		denial.addProperty("protectedOperation", true);
		Diagnostic diagnostic = diagnostic("USER_APPROVAL_REQUIRED", "diagnostic.user_approval_required", fallback,
				null, null);
		return new CommandOutcome(result(command, "rejected", currentRevision(command.workspaceId()),
				JsonNull.INSTANCE, JsonNull.INSTANCE, List.of(diagnostic), JsonNull.INSTANCE, denial), List.of());
	}

	private boolean approved(Command command, RequestContext context) {
		boolean trustedActor = context.actor() == UiCore.Actor.UI || context.actor() == UiCore.Actor.LEGACY_UI;
		if (!trustedActor && command.payload().has("taskAuthorizationId")) {
			var decision = taskAuthorization(command);
			return decision.allowed() && (command.operation() != Operation.RUN_SERVER || decision.serverEulaAccepted());
		}
		return trustedActor && command.payload().has("userApproved")
				&& command.payload().get("userApproved").isJsonPrimitive()
				&& command.payload().getAsJsonPrimitive("userApproved").isBoolean()
				&& command.payload().getAsJsonPrimitive("userApproved").getAsBoolean();
	}

	private TaskAuthorizationStore.Decision taskAuthorization(Command command) {
		try {
			Path target = command.operation() == Operation.CREATE_WORKSPACE
					? Path.of(requiredString(command.payload(), "workspaceFolderPath")) : workspaceRoot(command.workspaceId());
			String authorization = requiredString(command.payload(), "taskAuthorizationId");
			var decision = taskAuthorizations.authorize(authorization, target, command.operation());
			// A task's authority covers one root, so it may import only a ZIP inside that root.
			String archive = command.operation() == Operation.CREATE_WORKSPACE ? optionalString(command.payload(), "importArchivePath") : null;
			if (decision.allowed() && archive != null)
				return taskAuthorizations.authorize(authorization, Path.of(archive).toAbsolutePath().normalize().getParent(), command.operation());
			return decision;
		} catch (RuntimeException exception) {
			return new TaskAuthorizationStore.Decision(false, "TASK_AUTHORIZATION_INVALID", false);
		}
	}

	private CommandOutcome taskAuthorizationDenied(Command command, RequestContext context, String code) {
		JsonObject denial = new JsonObject();
		denial.addProperty("currentProfile", wire(context.permission()));
		denial.addProperty("requiredProfile", wire(context.permission()));
		denial.addProperty("approvalRequired", true); denial.addProperty("protectedOperation", true);
		return new CommandOutcome(result(command, "rejected", currentRevision(command.workspaceId()),
				JsonNull.INSTANCE, JsonNull.INSTANCE, List.of(diagnostic(code, "diagnostic.task_authorization_denied",
				"Task authority is unavailable, expired, revoked or outside its approved scope. Review it in AI and MCP.",
				"/taskAuthorizationId", null)), JsonNull.INSTANCE, denial), List.of());
	}

	private CommandOutcome createTaskAuthorization(Command command, RequestContext context) {
		if (context.actor() != UiCore.Actor.UI && context.actor() != UiCore.Actor.LEGACY_UI)
			return taskAuthorizationDenied(command, context, "TASK_AUTHORIZATION_USER_ONLY");
		try {
			if (!approved(command, context)) return taskAuthorizationDenied(command, context, "USER_APPROVAL_REQUIRED");
			Path root = command.payload().has("root") ? Path.of(requiredString(command.payload(), "root"))
					: workspaceRoot(command.workspaceId());
			List<String> capabilities = command.payload().getAsJsonArray("capabilities").asList().stream()
					.map(JsonElement::getAsString).toList();
			var transaction = store.coordinate(command.workspaceId(), command.expectedRevision(), state -> {
				try {
					return taskAuthorizations.issue(context.actor(), true, requiredString(command.payload(), "label"), root,
							capabilities, command.payload().get("ttlSeconds").getAsLong(),
							command.payload().has("serverEulaAccepted") && command.payload().get("serverEulaAccepted").getAsBoolean());
				} catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
			});
			var conflict = checkFailure(command, transaction); if (conflict != null) return conflict;
			return new CommandOutcome(result(command, "completed", transaction.revision(), JsonNull.INSTANCE,
					transaction.value(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of());
		} catch (Exception exception) {
			return failed(command, currentRevision(command.workspaceId()), diagnostic("TASK_AUTHORIZATION_INVALID",
					"diagnostic.task_authorization_invalid", exception.getMessage(), null, null));
		}
	}

	private CommandOutcome revokeTaskAuthorization(Command command, RequestContext context) {
		try {
			boolean localUser = context.actor() == UiCore.Actor.UI || context.actor() == UiCore.Actor.LEGACY_UI;
			if (!localUser && workspaceRoot(command.workspaceId()) == null) throw new IllegalStateException("Workspace root is unavailable");
			var transaction = store.coordinate(command.workspaceId(), command.expectedRevision(), state -> {
				try { return taskAuthorizations.revoke(requiredString(command.payload(), "authorizationId"), localUser ? null : workspaceRoot(command.workspaceId())); }
				catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
			});
			var conflict = checkFailure(command, transaction); if (conflict != null) return conflict;
			return new CommandOutcome(result(command, "completed", transaction.revision(), JsonNull.INSTANCE,
					transaction.value(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of());
		} catch (Exception exception) {
			return taskAuthorizationDenied(command, context, "TASK_AUTHORIZATION_INVALID");
		}
	}

	private QueryResult listTaskAuthorizations(Query query, WorkspaceState state, RequestContext context) {
		try {
			boolean localUser = context.actor() == UiCore.Actor.UI || context.actor() == UiCore.Actor.LEGACY_UI;
			if (!localUser && workspaceRoot(query.workspaceId()) == null) throw new IllegalStateException("Workspace root is unavailable");
			JsonObject data = new JsonObject(); data.addProperty("schemaVersion", "1.0");
			data.add("authorizations", GSON.toJsonTree(taskAuthorizations.list(localUser ? null : workspaceRoot(query.workspaceId()))));
			return querySuccess(query, state.revision(), data);
		} catch (Exception exception) {
			return queryFailure(query, state.revision(), diagnostic("TASK_AUTHORIZATION_UNAVAILABLE",
					"diagnostic.task_authorization_unavailable", "Task authorizations could not be read", null, null));
		}
	}

	private Path workspaceRoot(UUID workspaceId) {
		if (workspaceRoots == null)
			return null;
		return workspaceRoots.apply(workspaceId);
	}

	private Path siblingOutput(UUID workspaceId, String outputName) {
		if (outputName == null || !outputName.matches("^[a-z][a-z0-9_-]{0,63}$"))
			throw new IllegalArgumentException("outputName must be a lowercase identifier");
		Path root = workspaceRoot(workspaceId);
		if (root == null)
			throw new IllegalArgumentException("Workspace root is not available");
		Path parent = root.toAbsolutePath().normalize().getParent();
		if (parent == null)
			throw new IllegalArgumentException("Workspace root has no parent directory");
		Path destination = parent.resolve(outputName).normalize();
		if (!destination.getParent().equals(parent))
			throw new IllegalArgumentException("outputName escapes the workspace parent");
		return destination;
	}

	private AssetPublishBatchService publishBatches(UUID workspaceId) {
		Path root = workspaceRoot(workspaceId);
		if (root == null)
			throw new IllegalStateException("Workspace root is not available");
		AssetWorkspaceService assets = new AssetWorkspaceService(root);
		return new AssetPublishBatchService(assets, new ResourcePackExportService(assets), history, clock);
	}

	private ResourcePackClientLoadService resourcePackClient(UUID workspaceId) {
		Path root = workspaceRoot(workspaceId);
		if (root == null)
			throw new IllegalStateException("Workspace root is not available");
		AssetWorkspaceService assets = new AssetWorkspaceService(root);
		return new ResourcePackClientLoadService(assets, new ResourcePackExportService(assets));
	}

	private QueryResult historyList(Query query, WorkspaceState state) {
		if (history == null)
			return queryFailure(query, state.revision(), historyUnavailable());
		try {
			List<RecoveryPoint> points = history.listRecoveryPoints();
			String currentRecoveryPointId = history.currentRecoveryPointId();
			JsonObject payload = query.payload();
			if (!cursorListRequested(payload)) {
				JsonObject projection = new JsonObject();
				projection.addProperty("currentRevision", state.revision());
				if (currentRecoveryPointId == null) projection.add("currentRecoveryPointId", JsonNull.INSTANCE);
				else projection.addProperty("currentRecoveryPointId", currentRecoveryPointId);
				JsonArray items = new JsonArray();
				points.forEach(point -> items.add(recoveryPoint(point)));
				projection.add("recoveryPoints", items);
				return querySuccess(query, state.revision(), projection);
			}

			int limit = listLimit(payload);
			String sort = optionalString(payload, "sort");
			if (sort == null || sort.isBlank()) sort = "-createdAt";
			JsonObject filter = payload.has("filter") && payload.get("filter").isJsonObject()
					? payload.getAsJsonObject("filter") : null;
			String search = filter != null && filter.has("search")
					? requiredString(filter, "search").toLowerCase(Locale.ROOT) : "";
			String actor = filter != null && filter.has("actor") ? requiredString(filter, "actor") : "";
			String source = filter != null && filter.has("source") ? requiredString(filter, "source") : "";
			Set<String> fields = listFields(payload, Set.of("id", "label", "actor", "source", "taskId", "createdAt"),
					"recovery point");
			Comparator<RecoveryPoint> comparator = recoveryPointComparator(sort);
			List<RecoveryPoint> filtered = points.stream()
					.filter(point -> search.isBlank() || point.label().toLowerCase(Locale.ROOT).contains(search)
							|| point.taskId().toLowerCase(Locale.ROOT).contains(search)
							|| point.source().wireName().contains(search))
					.filter(point -> actor.isBlank() || wire(point.actor()).equals(actor))
					.filter(point -> source.isBlank() || point.source().wireName().equals(source))
					.sorted(comparator).toList();
			String dataset = points.stream().map(RecoveryPoint::id).sorted()
					.reduce((left, right) -> left + "," + right).orElse("");
			String signature = "history|" + dataset + "|" + search + "|" + actor + "|" + source + "|" + sort + "|"
					+ listFieldSignature(fields) + "|" + limit;
			int from = listCursorOffset(payload, state.revision(), signature, filtered.size());
			int to = Math.min(from + limit, filtered.size());
			JsonArray items = new JsonArray();
			filtered.subList(from, to).forEach(point -> items.add(projectListFields(recoveryPoint(point), fields)));
			JsonObject projection = cursorListProjection(items, filtered.size(), limit, state.revision(), to, signature);
			projection.addProperty("currentRevision", state.revision());
			if (currentRecoveryPointId == null) projection.add("currentRecoveryPointId", JsonNull.INSTANCE);
			else projection.addProperty("currentRecoveryPointId", currentRecoveryPointId);
			projection.add("recoveryPoints", projection.remove("items"));
			return querySuccess(query, state.revision(), projection);
		} catch (ListCursorException exception) {
			throw exception;
		} catch (LocalHistoryException exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query, "HISTORY_READ_FAILED",
					"diagnostic.history_read_failed", "Local history could not be read.", null, null, exception));
		}
	}

	private QueryResult historyDiff(Query query, WorkspaceState state) {
		if (history == null)
			return queryFailure(query, state.revision(), historyUnavailable());
		String from;
		String to;
		try {
			from = requiredString(query.payload(), "fromRecoveryPointId");
			to = requiredString(query.payload(), "toRecoveryPointId");
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), invalidPayload(exception.getMessage()));
		}
		try {
			List<WorkspaceChange> changes = history.compare(from, to);
			JsonObject projection = new JsonObject();
			projection.addProperty("fromRecoveryPointId", from);
			projection.addProperty("toRecoveryPointId", to);
			projection.addProperty("baseRevision", state.revision());
			JsonArray items = new JsonArray();
			changes.forEach(change -> items.add(historyChange(change)));
			projection.add("changes", items);
			return querySuccess(query, state.revision(), projection);
		} catch (LocalHistoryException exception) {
			return queryFailure(query, state.revision(), failureDiagnostic(query, "HISTORY_DIFF_FAILED",
					"diagnostic.history_diff_failed", "The two recovery points could not be compared.", null, null,
					exception));
		}
	}

	private JsonObject recoveryPoint(RecoveryPoint point) {
		JsonObject json = new JsonObject();
		json.addProperty("id", point.id());
		json.addProperty("label", point.label());
		json.addProperty("actor", wire(point.actor()));
		json.addProperty("taskId", point.taskId());
		json.addProperty("source", point.source().wireName());
		json.addProperty("createdAt", point.createdAt().toString());
		return json;
	}

	private JsonObject historyChange(WorkspaceChange change) {
		JsonObject item = new JsonObject();
		item.addProperty("type", change.type().name().toLowerCase(Locale.ROOT));
		String path = change.path().replace('\\', '/');
		item.addProperty("path", path);
		if (!change.fieldChanges().isEmpty()) {
			JsonArray fieldChanges = new JsonArray();
			change.fieldChanges().forEach(fieldChange -> {
				JsonObject field = new JsonObject();
				field.addProperty("type", fieldChange.type().name().toLowerCase(Locale.ROOT));
				field.addProperty("pointer", fieldChange.pointer());
				fieldChanges.add(field);
			});
			item.add("fieldChanges", fieldChanges);
		}
		if ("workspace.mcreator".equals(path)) {
			item.addProperty("objectKind", "workspace");
			item.addProperty("objectName", "workspace");
		} else if (path.startsWith("elements/") && path.endsWith(".mod.json")
				&& path.indexOf('/', "elements/".length()) < 0) {
			item.addProperty("objectKind", "mod_element");
			item.addProperty("objectName", path.substring("elements/".length(), path.length() - ".mod.json".length()));
		} else if (path.startsWith("src/main/resources/assets/")) {
			item.addProperty("objectKind", "asset");
			item.addProperty("objectName", path.substring("src/main/resources/assets/".length()));
		} else if (path.startsWith("resources/assets/")) {
			item.addProperty("objectKind", "asset");
			item.addProperty("objectName", path.substring("resources/assets/".length()));
		}
		return item;
	}

	private Diagnostic historyUnavailable() {
		return diagnostic("HISTORY_UNAVAILABLE", "diagnostic.history_unavailable",
				"Local history is not available for this workspace.", null, null);
	}

	private CommandOutcome mutationOutcome(Command command, RequestContext context,
			TransactionResult<Mutation> transaction, String eventName, RecoveryPoint recoveryPoint) {
		CommandOutcome rejected = checkFailure(command, transaction);
		if (rejected != null)
			return rejected;
		Mutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());
		JsonObject payload = new JsonObject();
		payload.add("element", elementSummary(mutation.element()));
		JsonObject data = payload.deepCopy();
		Event event = event(command, transaction.revision(), mutation.sequence(), eventName, payload);
		return new CommandOutcome(result(command, "committed", transaction.revision(), recoveryPoint,
				JsonNull.INSTANCE, data, mutation.notes(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	/** Informs the caller which reference spellings were stored under the generator's mapped names. */
	private static List<Diagnostic> referenceRewriteNotes(UUID elementId, JsonArray rewrites) {
		List<Diagnostic> notes = new ArrayList<>();
		for (JsonElement raw : rewrites) {
			JsonObject rewrite = raw.getAsJsonObject();
			String path = elementPath(elementId) + rewrite.get("path").getAsString();
			JsonObject args = new JsonObject();
			args.addProperty("field", rewrite.get("path").getAsString());
			args.addProperty("reason", rewrite.get("from").getAsString() + " was stored as "
					+ rewrite.get("to").getAsString() + ", the name this generator maps.");
			notes.add(new Diagnostic("FIELD_REFERENCE_NORMALIZED", UiCore.Severity.INFO,
					LocalizedText.of("diagnostic.field_contract_invalid", "{field}: {reason}", args), path, elementId,
					true, List.of()));
		}
		return notes;
	}

	/**
	 * Warns about the fields that still name a deleted procedure. Deleting it stays possible, as in the desktop, but
	 * the workspace cannot be generated until these fields are cleared or the procedure exists again.
	 */
	private List<Diagnostic> danglingProcedureReferences(WorkspaceState before, Element removed) {
		if (!removed.type().equals("procedure")) return List.of();
		// Fields hold the internal name, which an imported element does not always share with its product name.
		JsonObject identity = mutations.elementIdentity(removed);
		Set<String> names = new HashSet<>(List.of(removed.id().toString(), removed.name()));
		if (identity.has("internalName")) names.add(identity.get("internalName").getAsString());
		List<Diagnostic> warnings = new ArrayList<>();
		for (JsonElement raw : references.projection(before, "").getAsJsonArray("edges")) {
			JsonObject edge = raw.getAsJsonObject();
			UUID source = UUID.fromString(edge.get("sourceId").getAsString());
			if (!edge.get("kind").getAsString().equals("procedure") || source.equals(removed.id())
					|| !names.contains(edge.get("target").getAsString())) continue;
			JsonObject args = new JsonObject();
			args.addProperty("source", before.element(source).name());
			args.addProperty("field", edge.get("sourcePath").getAsString());
			args.addProperty("target", removed.name());
			warnings.add(new Diagnostic("WORKSPACE_REFERENCE_DANGLING", UiCore.Severity.WARNING,
					LocalizedText.of("diagnostic.workspace_reference_dangling",
							"Element '{source}' still uses the deleted procedure '{target}' in {field}. Clear or replace that reference before generating.",
							args), elementPath(source) + edge.get("sourcePath").getAsString(), source, true, List.of()));
		}
		return warnings;
	}

	private CommandOutcome deleteOutcome(Command command, RequestContext context,
			TransactionResult<Mutation> transaction, RecoveryPoint recoveryPoint) {
		CommandOutcome rejected = checkFailure(command, transaction);
		if (rejected != null)
			return rejected;
		Mutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());
		JsonObject data = new JsonObject();
		data.addProperty("elementId", mutation.element().id().toString());
		JsonObject eventPayload = data.deepCopy();
		eventPayload.addProperty("name", mutation.element().name());
		Event event = event(command, transaction.revision(), mutation.sequence(), "mod_element_deleted", eventPayload);
		return new CommandOutcome(result(command, "committed", transaction.revision(), recoveryPoint,
				JsonNull.INSTANCE, data, mutation.notes(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private CommandOutcome checkFailure(Command command, TransactionResult<?> transaction) {
		if (transaction.status() == TransactionResult.Status.NOT_FOUND)
			return failed(command, 0, workspaceNotFound());
		if (transaction.status() != TransactionResult.Status.CONFLICT)
			return null;
		JsonObject conflict = new JsonObject();
		conflict.addProperty("expectedRevision", command.expectedRevision());
		conflict.addProperty("actualRevision", transaction.revision());
		JsonArray paths = new JsonArray();
		transaction.changedPaths().forEach(paths::add);
		conflict.add("changedPaths", paths);
		Diagnostic diagnostic = diagnostic("WORKSPACE_REVISION_CONFLICT", "diagnostic.workspace_revision_conflict",
				"The workspace changed after this request was created.", null, null);
		return new CommandOutcome(result(command, "rejected", transaction.revision(), JsonNull.INSTANCE,
				JsonNull.INSTANCE, List.of(diagnostic), conflict, JsonNull.INSTANCE), List.of());
	}

	private JsonObject workbench(WorkspaceState state, RequestContext context) {
		JsonObject projection = new JsonObject();
		JsonObject workspace = new JsonObject();
		workspace.addProperty("id", state.id().toString());
		workspace.addProperty("name", state.name());
		workspace.addProperty("kind", state.kind());
		workspace.addProperty("revision", state.revision());
		workspace.addProperty("dirty", state.dirty());
		workspace.add("generator", state.generator());
		JsonObject gradleProject = gradleProject(state);
		if (gradleProject != null) workspace.add("gradleProject", gradleProject);
		JsonObject lock = new JsonObject();
		lock.addProperty("state", context.permission() == PermissionProfile.READ_ONLY ? "read_only" : "write_available");
		lock.add("holder", JsonNull.INSTANCE);
		workspace.add("lock", lock);
		JsonObject compatibility = new JsonObject();
		compatibility.addProperty("mode", "upstream");
		compatibility.addProperty("unknownDataPreserved", true);
		workspace.add("compatibility", compatibility);
		projection.add("workspace", workspace);

		JsonObject permission = new JsonObject();
		permission.addProperty("profile", wire(context.permission()));
		permission.addProperty("canRequestElevation", true);
		permission.addProperty("protectedOperationsAlwaysConfirm", true);
		projection.add("permission", permission);
		JsonObject connection = new JsonObject();
		connection.addProperty("core", "connected");
		connection.addProperty("network", "online");
		connection.addProperty("bridge", "ready");
		projection.add("connection", connection);
		projection.add("elementCounts", elementCounts(state.elements()));
		projection.add("activeTasks", toArray(tasks.active(state.id())));
		projection.add("recentTasks", toArray(tasks.recent(state.id())));
		projection.add("capabilities", capabilities(context, state));
		JsonArray recent = new JsonArray();
		state.recentElements(12).forEach(element -> recent.add(elementSummary(element)));
		projection.add("recentElements", recent);
		return projection;
	}

	private JsonObject elementList(WorkspaceState state, JsonObject payload) {
		int page = payload.has("page") ? requiredInt(payload, "page") : 1;
		int pageSize = payload.has("limit") ? requiredInt(payload, "limit") : requiredInt(payload, "pageSize");
		if (page < 1) throw new IllegalArgumentException("page must be at least 1");
		if (pageSize < 1 || pageSize > 200) throw new IllegalArgumentException("page size must be between 1 and 200");
		JsonObject filter = payload.has("filter") && payload.get("filter").isJsonObject()
				? payload.getAsJsonObject("filter") : null;
		String search = listSearch(payload, filter);
		Set<String> types = listSet(payload, filter, "types");
		Set<String> states = listSet(payload, filter, "states");
		Boolean firstParty = listBoolean(filter, "firstParty");
		String sort = optionalString(payload, "sort");
		if (sort == null || sort.isBlank()) sort = "name";
		Set<String> fields = listFields(payload);
		String cursor = optionalString(payload, "cursor");
		Comparator<Element> comparator = elementListComparator(sort);
		List<Element> filtered = state.elements().stream()
				.filter(element -> search.isBlank() || element.name().contains(search)
						|| element.displayName().toLowerCase(Locale.ROOT).contains(search))
				.filter(element -> types.isEmpty() || types.contains(element.type()))
				.filter(element -> states.isEmpty() || states.contains(element.state()))
				.filter(element -> firstParty == null || firstParty == ElementCoverageCatalog.isFirstParty(element.type()))
				.sorted(comparator).toList();
		String querySignature = elementListQuerySignature(search, types, states, firstParty, sort, fields, pageSize);
		int from = cursor == null || cursor.isBlank()
				? Math.min((page - 1) * pageSize, filtered.size())
				: Math.min(decodeListCursor(cursor, state.revision(), querySignature), filtered.size());
		int to = Math.min(from + pageSize, filtered.size());
		JsonObject result = new JsonObject();
		JsonArray items = new JsonArray();
		filtered.subList(from, to).forEach(element -> items.add(elementListItem(element, fields)));
		result.add("items", items);
		result.addProperty("page", from / pageSize + 1);
		result.addProperty("pageSize", pageSize);
		result.addProperty("total", filtered.size());
		if (to < filtered.size())
			result.addProperty("nextCursor", encodeListCursor(state.revision(), to, querySignature));
		else
			result.add("nextCursor", JsonNull.INSTANCE);
		JsonArray availableTypes = new JsonArray();
		availableElementTypes(state).forEach(availableTypes::add);
		result.add("availableTypes", availableTypes);
		return result;
	}

	/**
	 * First-party types the workspace generator declares templates for, so a data pack is not offered blocks or items.
	 * Without a loaded generator the whole slice stays; preview targets negotiate their own element scope.
	 */
	static List<String> availableElementTypes(WorkspaceState state) {
		String generator = optionalString(state.generator(), "id");
		if (generator == null || !net.mcreator.generator.Generator.GENERATOR_CACHE.containsKey(generator)
				|| dev.copperbench.tracks.VersionTrackCatalog.official().requiresPreview(generator))
			return ElementCoverageCatalog.FIRST_PARTY_SLICE;
		return ElementCoverageCatalog.FIRST_PARTY_SLICE.stream()
				.filter(type -> dev.copperbench.release.GeneratorElementCapabilityCatalog.decision(generator, type).generatable())
				.toList();
	}

	private static String listSearch(JsonObject payload, JsonObject filter) {
		String value = filter != null && filter.has("search") ? requiredString(filter, "search")
				: optionalString(payload, "search");
		return value == null ? "" : value.toLowerCase(Locale.ROOT);
	}

	private static Set<String> listSet(JsonObject payload, JsonObject filter, String property) {
		JsonArray values = filter != null && filter.has(property) ? filter.getAsJsonArray(property)
				: payload.has(property) ? payload.getAsJsonArray(property) : new JsonArray();
		return stringSet(values);
	}

	private static Boolean listBoolean(JsonObject filter, String property) {
		if (filter == null || !filter.has(property) || !filter.get(property).isJsonPrimitive()) return null;
		return filter.get(property).getAsBoolean();
	}

	private static boolean cursorListRequested(JsonObject payload) {
		return payload != null && (payload.has("cursor") || payload.has("limit") || payload.has("sort")
				|| payload.has("filter") || payload.has("fields"));
	}

	private static int listLimit(JsonObject payload) {
		int limit = payload.has("limit") ? requiredInt(payload, "limit") : 200;
		if (limit < 1 || limit > 200) throw new IllegalArgumentException("list limit must be between 1 and 200");
		return limit;
	}

	private static Set<String> listFields(JsonObject payload, Set<String> supported, String listName) {
		if (!payload.has("fields")) return Set.of();
		Set<String> fields = stringSet(payload.getAsJsonArray("fields"));
		if (fields.isEmpty() || !supported.containsAll(fields))
			throw new IllegalArgumentException("fields contains an unsupported " + listName + " field");
		return fields;
	}

	private static String listFieldSignature(Set<String> fields) {
		return fields.stream().sorted().reduce((left, right) -> left + "," + right).orElse("*");
	}

	private static JsonObject projectListFields(JsonObject value, Set<String> fields) {
		if (fields.isEmpty()) return value;
		JsonObject projected = new JsonObject();
		fields.stream().sorted().forEach(field -> projected.add(field, value.get(field)));
		return projected;
	}

	private static int listCursorOffset(JsonObject payload, long revision, String signature, int size) {
		String cursor = optionalString(payload, "cursor");
		return cursor == null || cursor.isBlank() ? 0 : Math.min(decodeListCursor(cursor, revision, signature), size);
	}

	private static JsonObject cursorListProjection(JsonArray items, int total, int limit, long revision, int to,
			String signature) {
		JsonObject projection = new JsonObject();
		projection.add("items", items);
		projection.addProperty("pageSize", limit);
		projection.addProperty("total", total);
		if (to < total) projection.addProperty("nextCursor", encodeListCursor(revision, to, signature));
		else projection.add("nextCursor", JsonNull.INSTANCE);
		return projection;
	}

	private static Comparator<JsonObject> registryEntryComparator(String registry, String sort) {
		boolean descending = sort.startsWith("-");
		String field = descending ? sort.substring(1) : sort;
		Comparator<JsonObject> comparator = switch (field) {
			case "name" -> Comparator.comparing(entry -> registryName(registry, entry), String.CASE_INSENSITIVE_ORDER);
			case "kind" -> Comparator.comparing(entry -> string(entry, "kind", ""));
			case "id" -> Comparator.comparing(entry -> string(entry, "id", ""));
			default -> throw new IllegalArgumentException("Unsupported registry entry sort: " + sort);
		};
		if (descending) comparator = comparator.reversed();
		return comparator.thenComparing(entry -> string(entry, "id", ""));
	}

	private static Comparator<RecoveryPoint> recoveryPointComparator(String sort) {
		boolean descending = sort.startsWith("-");
		String field = descending ? sort.substring(1) : sort;
		Comparator<RecoveryPoint> comparator = switch (field) {
			case "createdAt" -> Comparator.comparing(RecoveryPoint::createdAt);
			case "label" -> Comparator.comparing(RecoveryPoint::label, String.CASE_INSENSITIVE_ORDER);
			case "actor" -> Comparator.comparing(point -> wire(point.actor()));
			case "source" -> Comparator.comparing(point -> point.source().wireName());
			default -> throw new IllegalArgumentException("Unsupported recovery point sort: " + sort);
		};
		if (descending) comparator = comparator.reversed();
		return comparator.thenComparing(RecoveryPoint::id);
	}

	private static Comparator<AssetPublishBatchService.PublishBatch> publishBatchComparator(String sort) {
		boolean descending = sort.startsWith("-");
		String field = descending ? sort.substring(1) : sort;
		Comparator<AssetPublishBatchService.PublishBatch> comparator = switch (field) {
			case "createdAt" -> Comparator.comparing(AssetPublishBatchService.PublishBatch::createdAt);
			case "name" -> Comparator.comparing(AssetPublishBatchService.PublishBatch::name,
					String.CASE_INSENSITIVE_ORDER);
			case "assetCount" -> Comparator.comparingInt(AssetPublishBatchService.PublishBatch::assetCount);
			default -> throw new IllegalArgumentException("Unsupported publish batch sort: " + sort);
		};
		if (descending) comparator = comparator.reversed();
		return comparator.thenComparing(batch -> batch.id().toString());
	}

	private static Set<String> listFields(JsonObject payload) {
		return listFields(payload, Set.of("id", "type", "name", "displayName", "state", "ownership",
				"updatedAt", "firstParty", "diagnostics", "identity"), "mod element summary");
	}

	private static Comparator<Element> elementListComparator(String sort) {
		boolean descending = sort.startsWith("-");
		String field = descending ? sort.substring(1) : sort;
		Comparator<Element> primary = switch (field) {
			case "name" -> Comparator.comparing(Element::name);
			case "displayName" -> Comparator.comparing(Element::displayName, String.CASE_INSENSITIVE_ORDER);
			case "type" -> Comparator.comparing(Element::type);
			case "state" -> Comparator.comparing(Element::state);
			case "updatedAt" -> Comparator.comparing(Element::updatedAt);
			default -> throw new IllegalArgumentException("Unsupported list_mod_elements sort: " + sort);
		};
		if (descending) primary = primary.reversed();
		return primary.thenComparing(element -> element.id().toString());
	}

	private JsonObject elementListItem(Element element, Set<String> fields) {
		JsonObject summary = elementSummary(element);
		if (fields.isEmpty()) return summary;
		JsonObject projected = new JsonObject();
		fields.stream().sorted().filter(summary::has).forEach(field -> projected.add(field, summary.get(field)));
		return projected;
	}

	private static String elementListQuerySignature(String search, Set<String> types, Set<String> states,
			Boolean firstParty, String sort, Set<String> fields, int pageSize) {
		String typeKey = types.stream().sorted().reduce((left, right) -> left + "," + right).orElse("");
		String stateKey = states.stream().sorted().reduce((left, right) -> left + "," + right).orElse("");
		String fieldKey = fields.stream().sorted().reduce((left, right) -> left + "," + right).orElse("*");
		return search + "|" + typeKey + "|" + stateKey + "|" + firstParty + "|" + sort + "|" + fieldKey
				+ "|" + pageSize;
	}

	private static String encodeListCursor(long revision, int offset, String querySignature) {
		String raw = "v1:" + revision + ":" + offset + ":" + listCursorSignatureDigest(querySignature);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	private static String listCursorSignatureDigest(String querySignature) {
		try {
			byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
					.digest(querySignature.getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		} catch (java.security.NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is required for list cursor validation.", exception);
		}
	}

	private static int decodeListCursor(String cursor, long revision, String querySignature) {
		try {
			String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
			String[] parts = raw.split(":", 4);
			if (parts.length != 4 || !"v1".equals(parts[0]))
				throw ListCursorException.invalid("The list cursor format is invalid.");
			long cursorRevision = Long.parseLong(parts[1]);
			int offset = Integer.parseInt(parts[2]);
			String expectedQueryDigest = listCursorSignatureDigest(querySignature);
			if (cursorRevision != revision)
				throw ListCursorException.stale("The list cursor belongs to an older workspace revision.");
			if (!expectedQueryDigest.equals(parts[3]))
				throw ListCursorException.invalid("The list cursor does not match the current query.");
			if (offset < 0) throw ListCursorException.invalid("The list cursor offset is invalid.");
			return offset;
		} catch (ListCursorException exception) {
			throw exception;
		} catch (IllegalArgumentException exception) {
			throw ListCursorException.invalid("The list cursor could not be decoded.");
		}
	}

	private QueryResult editor(Query query, WorkspaceState state, RequestContext context) {
		if (!query.payload().keySet().equals(Set.of("elementId"))
				&& !(UiCore.EDITOR_SCHEMA_VERSION.equals(query.schemaVersion())
				&& query.payload().keySet().equals(Set.of("elementType")) && "block".equals(optionalString(query.payload(), "elementType"))))
			return queryFailure(query, state.revision(), invalidPayload("Select exactly one elementId, or use editor 1.1 block field discovery."));
		if (!query.payload().has("elementId") && "block".equals(optionalString(query.payload(), "elementType"))) {
			if (!UiCore.EDITOR_SCHEMA_VERSION.equals(query.schemaVersion()))
				return queryFailure(query, state.revision(), invalidPayload("Editor schema 1.0 requires elementId; use 1.1 for block field discovery."));
			JsonObject projection = new JsonObject();
			projection.add("fieldContract", FieldContractProjection.editor("block", state.generator().get("id").getAsString()));
			return querySuccess(query, state.revision(), projection);
		}
		UUID elementId = UUID.fromString(requiredString(query.payload(), "elementId"));
		Element element = state.element(elementId);
		if (element == null)
			return queryFailure(query, state.revision(), elementNotFound(elementId));
		boolean outsideSlice = !ElementCoverageCatalog.isFirstParty(element.type());
		boolean detached = element.ownership().equals("manual") && !element.type().equals("code");
		boolean readOnly = outsideSlice || detached || context.permission() == PermissionProfile.READ_ONLY;
		JsonObject projection = new JsonObject();
		projection.add("element", elementSummary(element));
		JsonObject configuration = mutations.elementConfiguration(element);
		Element displayed = element;
		if (configuration.has("effectiveValues")) {
			JsonObject effective = configuration.getAsJsonObject("effectiveValues");
			displayed = new Element(element.id(), element.type(), element.name(), effective.get("displayName").getAsString(),
					element.state(), element.ownership(), element.updatedAt(), effective);
			if ("drift".equals(optionalString(configuration, "status"))) {
				JsonObject choices = new JsonObject();
				for (String mode : List.of("adopt_definition", "reapply_declared")) {
					JsonObject candidate = mode.equals("adopt_definition") ? effective.deepCopy() : element.values().deepCopy();
					JsonObject resolution = new JsonObject();
					resolution.addProperty("mode", mode);
					resolution.add("sourceFingerprint", configuration.get("sourceFingerprint").deepCopy());
					candidate.add("configurationResolution", resolution);
					JsonArray changes = new JsonArray();
					candidate.entrySet().forEach(entry -> {
						JsonObject change = new JsonObject();
						change.addProperty("path", "/" + entry.getKey().replace("~", "~0").replace("/", "~1"));
						change.add("value", entry.getValue().deepCopy()); changes.add(change);
					});
					JsonObject payload = new JsonObject();
					payload.addProperty("elementId", element.id().toString()); payload.add("changes", changes);
					JsonObject operation = new JsonObject(); operation.addProperty("operation", "update_mod_element");
					operation.add("payload", payload); choices.add(mode, operation);
				}
				configuration.add("planOperations", choices);
			}
		}
		projection.add("configuration", configuration);
		JsonArray sections = editorSections(displayed, readOnly || "drift".equals(optionalString(configuration, "status")), state);
        if (Set.of("block", "recipe").contains(element.type()) && tracks.requiresPreview(optionalString(state.generator(), "id"))) {
            for (var section : sections) {
                var fields = section.getAsJsonObject().getAsJsonArray("fields");
                for (int index = fields.size() - 1; index >= 0; index--)
                    if (!PreviewElementFields.writable(optionalString(state.generator(), "id"), element.type(),
                            editorFieldName(fields.get(index).getAsJsonObject().get("path").getAsString()))) fields.remove(index);
            }
            for (int index = sections.size() - 1; index >= 0; index--)
                if (sections.get(index).getAsJsonObject().getAsJsonArray("fields").isEmpty()) sections.remove(index);
        }
        projection.add("sections", sections);
		projection.add("capabilities", capabilities(context, state));
		projection.add("sourceManagement", sourceManagementProjection(element, context));
		String generatorId = element.type().equals("block")
				? state.generator().get("id").getAsString() : optionalString(state.generator(), "id");
		JsonObject fieldContract = FieldContractProjection.editor(element.type(), generatorId);
		if (fieldContract != null) projection.add("fieldContract", fieldContract);
		if (UiCore.SCHEMA_VERSION.equals(query.schemaVersion())) projection = LegacyEditorProjection.project(projection);
		if (!outsideSlice)
			return querySuccess(query, state.revision(), projection);
		return new QueryResult("query_result", query.schemaVersion(), query.requestId(), query.workspaceId(),
				query.operation(), "succeeded", state.revision(), projection,
				List.of(diagnostic("ELEMENT_TYPE_OUTSIDE_FIRST_PARTY_SLICE",
						"diagnostic.element_type_outside_first_party_slice",
						"This element type is outside the supported Java catalog. The editor is read-only.", "/elementId",
						element.id())));
	}

	private QueryResult elementVisualPreview(Query query, WorkspaceState state) {
		UUID elementId = UUID.fromString(requiredString(query.payload(), "elementId"));
		Element element = state.element(elementId);
		if (element == null) return queryFailure(query, state.revision(), elementNotFound(elementId));
		try {
			if (query.payload().has("expectedUpdatedAt") && !element.updatedAt().toString().equals(requiredString(query.payload(), "expectedUpdatedAt")))
				throw new IllegalStateException("The element changed. Reload its editor before previewing it.");
			Path root = workspaceRoot(query.workspaceId());
			if (root == null) throw new IllegalArgumentException("Workspace root is unavailable.");
			JsonObject configuration = mutations.elementConfiguration(element);
			if ("unverified".equals(optionalString(configuration, "status"))) throw new IllegalStateException("The element definition could not be read.");
			JsonObject values = configuration.has("effectiveValues") ? configuration.getAsJsonObject("effectiveValues").deepCopy() : element.values().deepCopy();
			JsonArray changes = query.payload().has("changes") ? query.payload().getAsJsonArray("changes") : new JsonArray();
			if (changes.size() > 32) throw new IllegalArgumentException("Too many visual changes.");
			for (JsonElement raw : changes) {
				JsonObject change = raw.getAsJsonObject(); String path = requiredString(change, "path");
				if (!path.matches("/(?:fields/)?(?:texture(?:Top|Left|Front|Right|Back|Bottom|Base64)?|renderType|customModelName|modelResource|blockBase|plantType|mobModelName|mobModelTexture)"))
					throw new IllegalArgumentException("Not an appearance field: " + path);
				JsonPointerPatch.set(values, path, change.has("value") ? change.get("value") : JsonNull.INSTANCE);
				if (path.startsWith("/fields/")) values.remove(path.substring(8));
				else if (values.has("fields")) values.getAsJsonObject("fields").remove(path.substring(1));
			}
			JsonObject result = new JsonObject(); result.addProperty("schemaVersion", "1.0"); result.addProperty("elementId", elementId.toString());
			var generatorConfig = net.mcreator.generator.Generator.GENERATOR_CACHE.get(optionalString(state.generator(), "id"));
			JsonObject scene = element.ownership().equals("manual") ? dev.copperbench.assets.ModelPreviewService.unavailable("manually_managed")
					: new dev.copperbench.assets.ModelPreviewService(root, new dev.copperbench.assets.AssetWorkspaceService(root).list(),
						generatorConfig == null ? List.of() : generatorConfig.getCompatibleJavaModelKeys()).element(
						element.type(), element.name(), dev.copperbench.core.workspace.WorkspaceModIdentity.resolve(state), BlockFieldContract.merged(values));
			result.add("scene", scene); return querySuccess(query, state.revision(), result);
		} catch (java.io.IOException | IllegalArgumentException | IllegalStateException exception) {
			JsonObject args = new JsonObject(); args.addProperty("detail", exception.getMessage());
			return queryFailure(query, state.revision(), diagnostic("ELEMENT_PREVIEW_UNAVAILABLE", "diagnostic.asset_query_failed",
					exception.getMessage(), args, null, elementId));
		}
	}

	private QueryResult preview(Query query, WorkspaceState state) {
		UUID elementId = UUID.fromString(requiredString(query.payload(), "elementId"));
		Element element = state.element(elementId);
		if (element == null)
			return queryFailure(query, state.revision(), elementNotFound(elementId));
		if (element.ownership().equals("manual") && !element.type().equals("code"))
			return queryFailure(query, state.revision(), diagnostic("SOURCE_MANAGEMENT_DETACHED",
					"diagnostic.source_management_detached",
					"This element source is manually managed. Reattach it to the generator before editing structured fields.",
					elementPath(elementId) + "/ownership", elementId));
		JsonArray changes = query.payload().getAsJsonArray("changes");
		if (changes == null || changes.isEmpty())
			return queryFailure(query, state.revision(), invalidPayload("changes must not be empty"));
		JsonObject values = element.values().deepCopy();
		JsonArray changedPaths = new JsonArray();
		JsonArray changedFields = new JsonArray();
		Set<String> changedSections = new java.util.LinkedHashSet<>();
		for (JsonElement rawChange : changes) {
			JsonObject change = rawChange.getAsJsonObject();
			String pointer = requiredString(change, "path");
			JsonPointerPatch.set(values, pointer, change.has("value") ? change.get("value") : JsonNull.INSTANCE);
			changedPaths.add(elementPath(elementId) + pointer);
			String sectionId = stage12SectionOrder(element.type()) == null ? "general"
					: stage12SectionId(element.type(), pointer);
			changedSections.add(sectionId);
			JsonObject changedField = new JsonObject();
			changedField.addProperty("path", pointer);
			changedField.addProperty("field", editorFieldName(pointer));
			changedField.addProperty("sectionId", sectionId);
			changedFields.add(changedField);
		}
		if (element.type().equals("function")) FunctionFieldContract.reconcileEditedAliases(values, changes);
		if (element.type().equals("code")) CodeFieldContract.reconcileEditedAliases(values, changes);
		if (element.type().equals("procedure")) ProcedureFieldContract.reconcileEditedAliases(values, changes);
		SpecializedFieldContract.reconcileEditedAliases(element.type(), values, changes);
		GenericFieldInputContract.reconcileEditedAliases(element.type(), values, changes);
		Diagnostic diagnostic = validateElementValues(elementId, element.type(), values);
		if (element.type().equals("procedure")) {
			var preservation = ProcedureFieldContract.irEditIssue(element.values(), changes);
			if (preservation != null) diagnostic = blockFieldDiagnostic(elementId, preservation);
		}
		if (element.type().equals("block")) {
			BlockFieldContract.reconcileEditedAliases(values, changes);
			diagnostic = validateElementValues(elementId, element.type(), values);
		}
		if (diagnostic == null) {
			if (element.type().equals("procedure")) ProcedureFieldContract.normalize(values, elementId);
			WorkspaceState candidate = state.copy();
			String name = values.has("displayName") && values.get("displayName").isJsonPrimitive()
					? values.get("displayName").getAsString() : element.displayName();
			candidate.replaceElement(new Element(element.id(), element.type(), element.name(), name, element.state(),
					element.ownership(), element.updatedAt(), values));
			try { mutations.validateWorkspacePlan(state, candidate); }
			catch (ElementFieldException exception) {
				diagnostic = blockFieldDiagnostic(elementId, new BlockFieldContract.Issue(exception.code(), exception.path(), exception.getMessage()));
			} catch (Exception exception) {
				diagnostic = blockFieldDiagnostic(elementId, new BlockFieldContract.Issue("ELEMENT_PREVIEW_REJECTED", "/configuration", exception.getMessage()));
			}
		}
		JsonObject projection = new JsonObject();
		projection.addProperty("elementId", elementId.toString());
		projection.addProperty("baseRevision", state.revision());
		projection.addProperty("canApply", diagnostic == null);
		projection.add("changedPaths", changedPaths);
		projection.add("candidateValues", values);
		JsonArray diagnostics = new JsonArray();
		if (diagnostic != null)
			diagnostics.add(GSON.toJsonTree(diagnostic));
		projection.add("diagnostics", diagnostics);
		JsonObject semanticSummary = new JsonObject();
		semanticSummary.addProperty("changedFieldCount", changedFields.size());
		semanticSummary.add("changedFields", changedFields);
		semanticSummary.add("sections", GSON.toJsonTree(changedSections));
		projection.add("semanticSummary", semanticSummary);
		projection.add("generationImpact", generationImpact(state, element.type(), changedSections));
		return querySuccess(query, state.revision(), projection);
	}

	/**
	 * Stage 12 keeps the Stage 11 wire and persistence contract intact while adding a domain-oriented
	 * projection for the high-complexity P0 types. Every leaf still appears exactly once, and fields
	 * that Copperbench does not understand are deliberately collected under {@code advanced} instead
	 * of being omitted. That makes the typed UI safe for upstream/newer-generator round trips.
	 */
	private JsonArray editorSections(Element element, boolean readOnly, WorkspaceState state) {
		JsonArray fields = new JsonArray();
		flattenFields(element.values(), "", fields, readOnly, element.type(), state);
		appendMissingStage12Fields(element.values(), fields, readOnly, element.type(), state);
		if (fields.isEmpty())
			fields.add(editorField("/displayName", "Display name", element.displayName(), readOnly, element.type(), state));

		List<String> order = stage12SectionOrder(element.type());
		if (order == null)
			return singleEditorSection("general", "General", fields);

		List<JsonArray> grouped = new ArrayList<>();
		for (int index = 0; index < order.size(); index++) grouped.add(new JsonArray());
		for (JsonElement rawField : fields) {
			JsonObject field = rawField.getAsJsonObject();
			String sectionId = stage12SectionId(element.type(), field.get("path").getAsString());
			int sectionIndex = order.indexOf(sectionId);
			if (sectionIndex < 0) sectionIndex = order.indexOf("advanced");
			grouped.get(sectionIndex).add(field);
		}

		JsonArray sections = new JsonArray();
		for (int index = 0; index < order.size(); index++) {
			if (grouped.get(index).isEmpty()) continue;
			String id = order.get(index);
			sections.add(editorSection(id, stage12SectionTitle(id), grouped.get(index)));
		}
		return sections;
	}

	private JsonObject generationImpact(WorkspaceState state, String elementType, Set<String> sections) {
		JsonObject impact = new JsonObject();
		impact.addProperty("scope", "element");
		impact.addProperty("requiresRegeneration", true);
		impact.addProperty("generatorId", state.generator().has("id") ? state.generator().get("id").getAsString() : "");
		impact.addProperty("loader", state.generator().has("loader") ? state.generator().get("loader").getAsString() : "");
		impact.addProperty("minecraftVersion", state.generator().has("minecraftVersion")
				? state.generator().get("minecraftVersion").getAsString() : "");
		Set<String> domains = new java.util.LinkedHashSet<>();
		for (String section : sections) {
			switch (elementType) {
				case "livingentity" -> {
					if (Set.of("appearance", "resources").contains(section)) domains.add("client_resources");
					if (Set.of("behavior", "events", "spawning").contains(section)) domains.add("entity_behavior");
					if (Set.of("attributes", "equipment").contains(section)) domains.add("entity_definition");
				}
				case "biome", "dimension" -> {
					if (Set.of("generation", "spawning", "environment", "climate").contains(section)) domains.add("worldgen");
					if (Set.of("appearance", "resources").contains(section)) domains.add("client_resources");
				}
				case "gui" -> {
					if (Set.of("layout", "components", "behavior").contains(section)) domains.add("ui_layout");
					if (section.equals("resources")) domains.add("client_resources");
				}
				case "overlay" -> {
					if (Set.of("layout", "components", "behavior").contains(section)) domains.add("ui_overlay");
					if (section.equals("resources")) domains.add("client_resources");
				}
				case "projectile", "specialentity" -> {
					if (Set.of("appearance", "resources").contains(section)) domains.add("client_resources");
					if (Set.of("behavior", "events", "spawning").contains(section)) domains.add("entity_behavior");
					if (Set.of("attributes", "equipment").contains(section)) domains.add("entity_definition");
				}
				case "feature", "structure", "fluid", "plant" -> {
					if (Set.of("generation", "behavior", "events", "attributes").contains(section)) domains.add("worldgen");
					if (Set.of("appearance", "resources").contains(section)) domains.add("client_resources");
				}
				case "armor", "tool", "enchantment", "potion", "potioneffect", "damagetype", "attribute",
						"itemextension" -> {
					if (Set.of("appearance", "resources").contains(section)) domains.add("client_resources");
					if (Set.of("attributes", "equipment").contains(section)) domains.add("combat_definition");
					if (Set.of("behavior", "events").contains(section)) domains.add("element_behavior");
				}
				case "command", "gamerule", "keybind", "painting", "particle", "tab", "armortrim",
						"bannerpattern", "villagerprofession", "villagertrade", "code" -> {
					if (Set.of("appearance", "resources").contains(section)) domains.add("client_resources");
					if (Set.of("attributes", "equipment").contains(section)) domains.add("element_definition");
					if (Set.of("behavior", "events").contains(section)) domains.add("element_behavior");
				}
				default -> domains.add("element_source");
			}
		}
		if (domains.isEmpty()) domains.add("element_source");
		impact.add("affectedDomains", GSON.toJsonTree(domains));
		return impact;
	}

	private JsonArray singleEditorSection(String id, String title, JsonArray fields) {
		JsonArray sections = new JsonArray();
		sections.add(editorSection(id, title, fields));
		return sections;
	}

	private JsonObject editorSection(String id, String title, JsonArray fields) {
		JsonObject section = new JsonObject();
		section.addProperty("id", id);
		section.add("title", localized(editorSectionKey(id), title));
		section.add("fields", fields);
		return section;
	}

	private String editorSectionKey(String id) {
		return switch (id) {
			case "general" -> "editor.section.general";
			case "identity" -> "editor.section.identity";
			case "appearance" -> "editor.section.appearance";
			case "resources" -> "editor.section.resources";
			case "attributes" -> "editor.section.attributes";
			case "behavior" -> "editor.section.behavior";
			case "equipment" -> "editor.section.equipment";
			case "spawning" -> "editor.section.spawning";
			case "events" -> "editor.section.events";
			case "climate" -> "editor.section.climate";
			case "generation" -> "editor.section.generation";
			case "environment" -> "editor.section.environment";
			case "layout" -> "editor.section.layout";
			case "components" -> "editor.section.components";
			case "advanced" -> "editor.section.advanced";
			default -> "editor.section.general";
		};
	}

	private List<String> stage12SectionOrder(String elementType) {
		return switch (elementType) {
			case "livingentity" -> List.of("identity", "appearance", "resources", "attributes", "behavior",
					"equipment", "spawning", "events", "advanced");
			case "biome" -> List.of("identity", "climate", "appearance", "generation", "spawning", "resources",
					"advanced");
			case "dimension" -> List.of("identity", "environment", "appearance", "generation", "resources",
					"advanced");
			case "gui" -> List.of("identity", "layout", "components", "behavior", "resources", "advanced");
			case "overlay" -> List.of("layout", "components", "behavior", "resources", "advanced");
			case "projectile", "specialentity" -> List.of("identity", "appearance", "resources", "attributes",
					"equipment", "spawning", "behavior", "events", "advanced");
			case "feature", "structure", "fluid", "plant" -> List.of("identity", "appearance", "resources",
					"attributes", "generation", "behavior", "events", "advanced");
			case "armor", "tool", "enchantment", "potion", "potioneffect", "damagetype", "attribute",
					"itemextension" -> List.of("identity", "appearance", "resources", "attributes", "equipment",
					"behavior", "events", "advanced");
			case "command", "gamerule", "keybind", "painting", "particle", "tab", "armortrim",
					"bannerpattern", "villagerprofession", "villagertrade", "code" -> List.of("identity",
					"appearance", "resources", "attributes", "equipment", "behavior", "events", "advanced");
			default -> null;
		};
	}

	private String stage12SectionId(String elementType, String path) {
		String field = editorFieldName(path).toLowerCase(Locale.ROOT);
		if (Set.of("displayname", "name", "description", "mobname", "moblabel", "title").contains(field))
			return "identity";

		return switch (elementType) {
			case "livingentity" -> livingEntitySection(field);
			case "biome" -> biomeSection(field);
			case "dimension" -> dimensionSection(field);
			case "gui" -> guiSection(field);
			case "overlay" -> overlaySection(field);
			case "projectile", "specialentity" -> entitySupportSection(elementType, field);
			case "feature", "structure", "fluid", "plant" -> worldgenSupportSection(elementType, field);
			case "armor", "tool", "enchantment", "potion", "potioneffect", "damagetype", "attribute",
					"itemextension" -> combatSupportSection(elementType, field);
			case "command", "gamerule", "keybind", "painting", "particle", "tab", "armortrim",
					"bannerpattern", "villagerprofession", "villagertrade", "code" -> systemSupportSection(elementType, field);
			default -> "advanced";
		};
	}

	private String livingEntitySection(String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (Set.of("modelwidth", "modelheight", "modelshadowsize", "mountedyoffset", "visualscale",
				"boundingboxscale", "transparentmodelcondition", "isshakingcondition", "solidboundingbox",
				"hasspawnegg", "spawneggbasecolor", "spawneggdotcolor", "bossbarcolor", "bossbartype").contains(field)
				|| field.contains("model")) return "appearance";
		if (Set.of("attackstrength", "attackknockback", "knockbackresistance", "movementspeed", "stepheight",
				"armorbasevalue", "trackingrange", "followrange", "health", "xpamount").contains(field))
			return "attributes";
		if (field.startsWith("equipment") || Set.of("mobdrop", "guiboundto", "inventorysize",
				"inventorystacksize", "rangedattackitem", "breedtriggeritems", "creativetabs").contains(field))
			return "equipment";
		if (field.contains("spawn") || field.equals("restrictionbiomes") || field.equals("doesdespawnwhenidle"))
			return "spawning";
		if (isProcedureReferenceField(field)) return "events";
		if (field.equals("aixml") || field.equals("aibase") || field.equals("hasai") || field.equals("ranged")
				|| field.equals("rangeditemtype") || field.equals("rangedattackinterval")
				|| field.equals("rangedattackradius") || field.equals("breedable") || field.equals("tameable")
				|| field.equals("ridable") || field.startsWith("cancontrol") || field.startsWith("immuneto")
				|| field.equals("watermob") || field.equals("flyingmob") || field.equals("disablecollisions")
				|| field.equals("mobbehaviourtype") || field.equals("mobcreaturetype") || field.equals("isboss")
				|| field.equals("entitydataentries") || field.equals("animations")
				|| field.equals("sensitivetovibration") || field.equals("vibrationalevents")) return "behavior";
		return "advanced";
	}

	private String overlaySection(String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (field.equals("spacingx") || field.equals("spacingy") || field.equals("offsetx") || field.equals("offsety")
				|| field.equals("snapongrid")) return "layout";
		if (field.equals("components")) return "components";
		if (field.equals("priority") || field.equals("overlaytarget") || field.equals("displaycondition"))
			return "behavior";
		return "advanced";
	}

	private String biomeSection(String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (field.contains("temperature") || field.contains("rain") || field.contains("downfall")
				|| field.contains("climate") || field.contains("precipitation")) return "climate";
		if (field.contains("color") || field.contains("fog") || field.contains("sky") || field.contains("grass")
				|| field.contains("foliage") || field.contains("water") || field.contains("particle")
				|| field.contains("ambient")) return "appearance";
		if (field.contains("spawn") || field.contains("creature") || field.contains("mob")) return "spawning";
		if (field.contains("feature") || field.contains("structure") || field.contains("ore")
				|| field.contains("tree") || field.contains("carver") || field.contains("generation")
				|| field.contains("surface")) return "generation";
		return "advanced";
	}

	private String dimensionSection(String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (field.contains("fog") || field.contains("sky") || field.contains("cloud") || field.contains("sun")
				|| field.contains("moon") || field.contains("color")) return "appearance";
		if (field.startsWith("generate") || field.contains("biome") || field.contains("structure")
				|| field.contains("feature") || field.contains("worldgen") || field.contains("ore")) return "generation";
		if (field.contains("height") || field.contains("scale") || field.contains("skylight")
				|| field.contains("natural") || field.contains("bed") || field.contains("respawn")
				|| field.contains("portal") || field.contains("infiniburn") || field.contains("ambientlight")
				|| field.contains("ultrawarm") || field.contains("ceiling")) return "environment";
		return "advanced";
	}

	private String guiSection(String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (field.equals("width") || field.equals("height") || field.endsWith("x") || field.endsWith("y")
				|| field.contains("anchor") || field.contains("offset") || field.contains("background")) return "layout";
		if (field.contains("component") || field.contains("button") || field.contains("label")
				|| field.contains("slot") || field.contains("checkbox") || field.contains("textfield")
				|| field.contains("image") || field.contains("widget")) return "components";
		if (field.contains("pause") || field.contains("container") || field.contains("inventory")
				|| isProcedureReferenceField(field)) return "behavior";
		return "advanced";
	}

	private String entitySupportSection(String elementType, String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (isProcedureReferenceField(field)) return "events";
		if (field.contains("model") || field.contains("render") || field.contains("texture")
				|| field.contains("particle") || field.contains("color") || field.contains("transluc")) return "appearance";
		if (field.contains("item") || field.contains("drop") || field.contains("inventory")
				|| field.contains("equipment")) return "equipment";
		if (field.contains("spawn") || field.contains("biome")) return "spawning";
		if (field.contains("damage") || field.contains("power") || field.contains("knockback")
				|| field.contains("speed") || field.contains("range") || field.contains("width")
				|| field.contains("height") || field.contains("scale") || field.contains("health")) return "attributes";
		if (elementType.equals("projectile") && field.equals("actionSound".toLowerCase(Locale.ROOT))) return "resources";
		return "behavior";
	}

	private String worldgenSupportSection(String elementType, String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (isProcedureReferenceField(field)) return "events";
		if (field.contains("model") || field.contains("render") || field.contains("texture")
				|| field.contains("particle") || field.contains("fog") || field.contains("color")
				|| field.contains("emissive")) return "appearance";
		if (field.contains("generation") || field.contains("placement") || field.contains("biome")
				|| field.contains("structure") || field.contains("feature") || field.contains("pool")
				|| field.contains("height") || field.contains("terrain") || field.contains("ore")) return "generation";
		if (field.contains("hardness") || field.contains("resistance") || field.contains("luminance")
				|| field.contains("speed") || field.contains("slipper") || field.contains("light")) return "attributes";
		if (elementType.equals("plant") && (field.contains("drop") || field.contains("pickitem")
				|| field.contains("strippingresult"))) return "resources";
		return "behavior";
	}

	private String combatSupportSection(String elementType, String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (isProcedureReferenceField(field)) return "events";
		if (field.contains("model") || field.contains("render") || field.contains("texture")
				|| field.contains("color") || field.contains("glow") || field.contains("transluc")) return "appearance";
		if (field.contains("item") || field.contains("helmet") || field.contains("body")
				|| field.contains("legging") || field.contains("boot") || field.contains("material")
				|| field.contains("repair") || field.contains("ingredient")) return "equipment";
		if (field.contains("damage") || field.contains("attack") || field.contains("speed")
				|| field.contains("level") || field.contains("weight") || field.contains("duration")
				|| field.contains("amplifier") || field.contains("value") || field.contains("power")
				|| field.startsWith("min") || field.startsWith("max") || field.contains("count")) return "attributes";
		if (elementType.equals("attribute") && field.contains("entity")) return "behavior";
		return "behavior";
	}

	private String systemSupportSection(String elementType, String field) {
		if (isResourceReferenceField(field)) return "resources";
		if (isProcedureReferenceField(field)) return "events";
		if (field.contains("model") || field.contains("render") || field.contains("texture")
				|| field.contains("color") || field.contains("icon") || field.contains("particle")) return "appearance";
		if (field.contains("item") || field.contains("price") || field.contains("offer")
				|| field.contains("profession") || field.contains("pointofinterest")) return "equipment";
		if (field.contains("value") || field.contains("level") || field.contains("duration")
				|| field.contains("scale") || field.contains("size") || field.contains("count")) return "attributes";
		if (elementType.equals("code") && field.equals("code")) return "behavior";
		return "behavior";
	}

	private String stage12SectionTitle(String id) {
		return switch (id) {
			case "identity" -> "Identity";
			case "appearance" -> "Appearance";
			case "resources" -> "Resources";
			case "attributes" -> "Attributes";
			case "behavior" -> "Behavior";
			case "equipment" -> "Equipment & Inventory";
			case "spawning" -> "Spawning";
			case "events" -> "Events & Procedures";
			case "climate" -> "Climate";
			case "generation" -> "Generation";
			case "environment" -> "Environment";
			case "layout" -> "Layout";
			case "components" -> "Components";
			case "advanced" -> "Advanced / Preserved";
			default -> displayName(id);
		};
	}

	private QueryResult previewDatagenOutput(Query query, WorkspaceState state) {
		UUID taskId = UUID.fromString(requiredString(query.payload(), "taskId"));
		JsonObject preview = tasks.previewDatagen(query.workspaceId(), taskId).orElse(null);
		if (preview == null)
			return queryFailure(query, state.revision(), diagnostic("DATAGEN_STAGING_NOT_FOUND",
					"diagnostic.datagen_staging_not_found", "The staged datagen output does not exist.",
					"/taskId", null));
		return querySuccess(query, state.revision(), preview);
	}

	private CommandOutcome publishDatagenOutput(Command command, RequestContext context) {
		UUID taskId;
		try {
			taskId = UUID.fromString(requiredString(command.payload(), "taskId"));
			requiredString(command.payload(), "manifestHash");
		} catch (RuntimeException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		}
		RecoveryPoint recoveryPoint;
		try {
			recoveryPoint = datagenRecoveryPoint(command, context, taskId);
		} catch (LocalHistoryException exception) {
			return automationRecoveryFailed(command, exception);
		}
		TransactionResult<DatagenMutation> transaction = store.transact(command.workspaceId(),
				command.expectedRevision(), state -> {
			WorkspaceState before = state.copy();
			JsonObject data;
			try {
				data = tasks.publishDatagen(command.workspaceId(), taskId, command.payload());
			} catch (RuntimeException exception) {
				return Decision.abort(DatagenMutation.rejected(failureDiagnostic(command,
						"DATAGEN_PUBLISH_FAILED", "diagnostic.datagen_publish_failed",
						"The staged datagen output could not be published.", "/taskId", null, exception)));
			}
			JsonArray changed = data.has("changedPaths") ? data.getAsJsonArray("changedPaths") : new JsonArray();
			if (changed.isEmpty()) {
				tasks.rollbackDatagenPublish(command.workspaceId(), taskId);
				return Decision.abort(DatagenMutation.rejected(diagnostic("DATAGEN_NO_CHANGES",
						"diagnostic.datagen_no_changes", "The staged datagen output has no changes to publish.",
						"/taskId", null)));
			}
			Diagnostic persistenceFailure = persistWorkspaceData(before, state, command);
			if (persistenceFailure != null) {
				tasks.rollbackDatagenPublish(command.workspaceId(), taskId);
				return Decision.abort(DatagenMutation.rejected(persistenceFailure));
			}
			List<String> paths = new ArrayList<>();
			changed.forEach(raw -> paths.add("/" + raw.getAsString()));
			return Decision.commit(DatagenMutation.success(data, state.nextEventSequence()), paths);
		});
		CommandOutcome rejected = checkFailure(command, transaction);
		if (rejected != null) return rejected;
		DatagenMutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());
		tasks.completeDatagenPublish(command.workspaceId(), taskId);
		Event event = event(command, transaction.revision(), mutation.sequence(), "datagen_published",
				mutation.data().deepCopy());
		return new CommandOutcome(result(command, "committed", transaction.revision(), recoveryPoint,
				JsonNull.INSTANCE, mutation.data(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private RecoveryPoint datagenRecoveryPoint(Command command, RequestContext context, UUID taskId)
			throws LocalHistoryException {
		if (history == null) return null;
		WorkspaceState current = store.read(command.workspaceId()).orElse(null);
		if (current == null || current.revision() != command.expectedRevision()) return null;
		return history.createRecoveryPoint(new RecoveryPointRequest("Before datagen publish", context.actor(),
				taskId.toString(), RecoveryPointSource.DATAGEN));
	}

	private CommandOutcome runServer(Command command, RequestContext context) {
		if (!approved(command, context))
			return approvalRequired(command, context,
					"Starting a dedicated test server requires explicit desktop EULA confirmation.");
		JsonObject payload = command.payload().deepCopy();
		payload.addProperty("eulaAccepted", true);
		Command approved = Command.of(command.requestId(), command.workspaceId(), command.expectedRevision(),
				command.operation(), payload);
		return startTask(approved);
	}

	private CommandOutcome runGameTest(Command command, RequestContext context) {
		JsonObject payload = command.payload().deepCopy();
		// Caller-supplied EULA flags are never authority. Legacy GameTest hosts may need a server grant.
		payload.remove("serverEulaAuthorized");
		boolean accepted = (context.actor() == UiCore.Actor.UI || context.actor() == UiCore.Actor.LEGACY_UI)
				&& payload.has("serverEulaAccepted") && payload.get("serverEulaAccepted").getAsBoolean();
		if (!accepted && payload.has("taskAuthorizationId")) {
			var decision = taskAuthorizations.authorize(payload.get("taskAuthorizationId").getAsString(),
					workspaceRoot(command.workspaceId()), "run_server");
			accepted = decision.allowed() && decision.serverEulaAccepted();
		}
		payload.addProperty("serverEulaAuthorized", accepted);
		return startTask(Command.of(command.requestId(), command.workspaceId(), command.expectedRevision(), command.operation(), payload));
	}

	private CommandOutcome prepareGameTests(Command command, RequestContext context) {
		try {
			if (history != null && currentRevision(command.workspaceId()) == command.expectedRevision())
				history.createRecoveryPoint(new RecoveryPointRequest("Before GameTest setup", context.actor(), ""));
			return startTask(command);
		} catch (LocalHistoryException exception) {
			return failed(command, currentRevision(command.workspaceId()), diagnostic("GAMETEST_RECOVERY_FAILED",
					"diagnostic.gametest_recovery_failed", "GameTest setup could not create its recovery point.", null, null));
		}
	}

	private CommandOutcome registryMutationOutcome(Command command, TransactionResult<RegistryMutation> transaction,
			RecoveryPoint recoveryPoint) {
		CommandOutcome rejected = checkFailure(command, transaction);
		if (rejected != null) return rejected;
		RegistryMutation mutation = transaction.value();
		if (transaction.status() == TransactionResult.Status.ABORTED)
			return failed(command, transaction.revision(), mutation.diagnostic());
		JsonObject eventPayload = mutation.data().deepCopy();
		Event event = event(command, transaction.revision(), mutation.sequence(), "registry_updated", eventPayload);
		return new CommandOutcome(result(command, "committed", transaction.revision(), recoveryPoint,
				JsonNull.INSTANCE, mutation.data(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event));
	}

	private RecoveryPoint registryRecoveryPoint(Command command, RequestContext context) throws LocalHistoryException {
		RecoveryPoint automated = automationRecoveryPoint(command, context);
		if (automated != null || history == null || (command.operation() != Operation.RENAME_REGISTRY_ENTRY
				&& command.operation() != Operation.DELETE_REGISTRY_ENTRY)) return automated;
		WorkspaceState current = store.read(command.workspaceId()).orElse(null);
		if (current == null || current.revision() != command.expectedRevision()) return null;
		String taskId = command.payload().has("clientMutationId")
				? command.payload().get("clientMutationId").getAsString() : command.requestId().toString();
		return history.createRecoveryPoint(new RecoveryPointRequest("Before registry mutation", context.actor(), taskId,
				RecoveryPointSource.REGISTRY));
	}

	private Diagnostic persistWorkspaceData(WorkspaceState before, WorkspaceState after, Command command) {
		try {
			mutations.persistWorkspaceData(before, after, command.operation());
			return null;
		} catch (Exception exception) {
			return failureDiagnostic(command, "WORKSPACE_PERSISTENCE_FAILED", "diagnostic.workspace_persistence_failed",
					"The structured workspace change could not be stored and was rolled back.", null, null, exception);
		}
	}

	private QueryResult procedureEditor(Query query, WorkspaceState state, RequestContext context) {
		UUID elementId = UUID.fromString(requiredString(query.payload(), "elementId"));
		Element element = state.element(elementId);
		if (element == null) return queryFailure(query, state.revision(), elementNotFound(elementId));
		if (!element.type().equals("procedure"))
			return queryFailure(query, state.revision(), diagnostic("PROCEDURE_ELEMENT_REQUIRED",
					"diagnostic.procedure_element_required", "The requested element is not a Procedure.",
					"/elementId", elementId));
		if (element.ownership().equals("manual"))
			return queryFailure(query, state.revision(), diagnostic("SOURCE_MANAGEMENT_DETACHED",
					"diagnostic.source_management_detached",
					"This Procedure source is manually managed. Reattach it before editing the generated Procedure graph.",
					elementPath(elementId) + "/ownership", elementId));
		ProcedureIr ir;
		try {
			ir = PROCEDURES.read(element.values(), elementId);
		} catch (RuntimeException exception) {
			return queryFailure(query, state.revision(), diagnostic("PROCEDURE_IR_INVALID",
					"diagnostic.procedure_ir_invalid", "The Procedure graph could not be parsed.",
					elementPath(elementId) + "/procedurexml", elementId));
		}
		JsonObject projection = procedureProjection(state, element, ir, context);
		List<Diagnostic> diagnostics = procedureDiagnostics(elementId, procedureIssues(ir));
		var preservation = ProcedureFieldContract.structuredEditIssue(element.values());
		if (preservation != null) {
			diagnostics = new ArrayList<>(diagnostics);
			diagnostics.add(blockFieldDiagnostic(elementId, preservation));
		}
		return new QueryResult("query_result", UiCore.SCHEMA_VERSION, query.requestId(), query.workspaceId(),
				query.operation(), "succeeded", state.revision(), projection, diagnostics);
	}

	private QueryResult previewProcedure(Query query, WorkspaceState state) {
		UUID elementId = UUID.fromString(requiredString(query.payload(), "elementId"));
		Element element = state.element(elementId);
		if (element == null) return queryFailure(query, state.revision(), elementNotFound(elementId));
		if (!element.type().equals("procedure"))
			return queryFailure(query, state.revision(), diagnostic("PROCEDURE_ELEMENT_REQUIRED",
					"diagnostic.procedure_element_required", "The requested element is not a Procedure.",
					"/elementId", elementId));
		JsonArray edits = query.payload().getAsJsonArray("edits");
		if (edits == null || edits.isEmpty())
			return queryFailure(query, state.revision(), invalidPayload("edits must not be empty"));
		var preservation = ProcedureFieldContract.structuredEditIssue(element.values());
		if (preservation != null) return queryFailure(query, state.revision(), blockFieldDiagnostic(elementId, preservation));
		ProcedureIr current = PROCEDURES.read(element.values(), elementId);
		ProcedureIr candidate = PROCEDURES.applyEdits(current, edits);
		List<ProcedureIr.ValidationIssue> issues = procedureIssues(candidate);
		JsonObject projection = new JsonObject();
		projection.addProperty("elementId", elementId.toString());
		projection.addProperty("baseRevision", state.revision());
		projection.addProperty("canSaveDraft", true);
		projection.addProperty("canGenerate", issues.stream().noneMatch(ProcedureIr.ValidationIssue::error));
		projection.add("candidateIr", PROCEDURES.toJson(candidate));
		projection.addProperty("sourcePreview", PROCEDURES.sourcePreview(candidate));
		projection.add("diagnostics", GSON.toJsonTree(procedureDiagnostics(elementId, issues)));
		JsonArray changedPaths = new JsonArray();
		changedPaths.add(elementPath(elementId) + "/procedureIr");
		changedPaths.add(elementPath(elementId) + "/procedurexml");
		projection.add("changedPaths", changedPaths);
		return querySuccess(query, state.revision(), projection);
	}

	private QueryResult workspaceReferences(Query query, WorkspaceState state) {
		String target = query.payload().has("target") && query.payload().get("target").isJsonPrimitive()
				? query.payload().get("target").getAsString() : "";
		return querySuccess(query, state.revision(), references.projection(state, target));
	}

	private QueryResult listRegistries(Query query, WorkspaceState state) {
		JsonObject payload = query.payload();
		String selected = payload.has("registry") && payload.get("registry").isJsonPrimitive()
				? payload.get("registry").getAsString() : "";
		if (!selected.isBlank() && !REGISTRY_NAMES.contains(selected))
			return queryFailure(query, state.revision(), invalidPayload("Unsupported registry: " + selected));
		JsonObject data = new JsonObject();
		JsonObject registries = state.registries();
		if (!cursorListRequested(payload)) {
			if (selected.isBlank()) data.add("registries", registries);
			else data.add(selected, registries.getAsJsonArray(selected));
			data.add("languageStats", languageStats(registries.getAsJsonArray("languageKeys")));
			data.addProperty("stableIds", true);
			data.addProperty("referenceAwareRename", true);
			return querySuccess(query, state.revision(), data);
		}

		if (selected.isBlank())
			return queryFailure(query, state.revision(), invalidPayload("registry is required for cursor pagination"));
		int limit = listLimit(payload);
		String sort = optionalString(payload, "sort");
		if (sort == null || sort.isBlank()) sort = "name";
		JsonObject filter = payload.has("filter") && payload.get("filter").isJsonObject()
				? payload.getAsJsonObject("filter") : null;
		String search = filter != null && filter.has("search")
				? requiredString(filter, "search").toLowerCase(Locale.ROOT) : "";
		Set<String> fields = listFields(payload, Set.of("id", "kind", "name", "key", "dataType", "scope",
				"namespace", "category", "value", "members", "translations", "files", "subtitle", "support"), "registry entry");
		List<JsonObject> entries = new ArrayList<>();
		registries.getAsJsonArray(selected).forEach(raw -> entries.add(raw.getAsJsonObject().deepCopy()));
		Comparator<JsonObject> comparator = registryEntryComparator(selected, sort);
		List<JsonObject> filtered = entries.stream()
				.filter(entry -> search.isBlank() || registryName(selected, entry).toLowerCase(Locale.ROOT).contains(search))
				.sorted(comparator).toList();
		String dataset = entries.stream().map(entry -> string(entry, "id", "")).sorted()
				.reduce((left, right) -> left + "," + right).orElse("");
		String signature = "registry|" + selected + "|" + dataset + "|" + search + "|" + sort + "|"
				+ listFieldSignature(fields) + "|" + limit;
		int from = listCursorOffset(payload, state.revision(), signature, filtered.size());
		int to = Math.min(from + limit, filtered.size());
		JsonArray items = new JsonArray();
		filtered.subList(from, to).forEach(entry -> items.add(projectListFields(entry, fields)));
		data = cursorListProjection(items, filtered.size(), limit, state.revision(), to, signature);
		data.addProperty("registry", selected);
		data.add("languageStats", languageStats(registries.getAsJsonArray("languageKeys")));
		data.addProperty("stableIds", true);
		data.addProperty("referenceAwareRename", true);
		return querySuccess(query, state.revision(), data);
	}

	private QueryResult planProcedureRefactor(Query query, WorkspaceState state, RequestContext context) {
		JsonObject payload = query.payload();
		String kind = requiredString(payload, "kind");
		RefactorDraft draft = switch (kind) {
			case "extract_node" -> extractProcedureNode(state, payload);
			case "replace_call_target" -> replaceProcedureCallTarget(state, payload);
			case "replace_resource_target" -> replaceProcedureResourceTarget(state, payload);
			default -> RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_KIND_UNSUPPORTED",
					"diagnostic.procedure_refactor_kind_unsupported", "The requested Procedure refactor is not supported.",
					"/kind", null));
		};
		if (draft.diagnostic() != null) return queryFailure(query, state.revision(), draft.diagnostic());
		JsonObject planPayload = new JsonObject();
		planPayload.addProperty("expectedRevision", requiredLong(payload, "expectedRevision"));
		planPayload.addProperty("idempotencyKey", requiredString(payload, "idempotencyKey"));
		planPayload.addProperty("requireRecoveryPoint", true);
		planPayload.add("operations", draft.operations());
		return plans.plan(Query.of(query.requestId(), query.workspaceId(), query.operation(), planPayload), context);
	}

	private RefactorDraft extractProcedureNode(WorkspaceState state, JsonObject payload) {
		UUID elementId = UUID.fromString(requiredString(payload, "elementId"));
		UUID nodeId = UUID.fromString(requiredString(payload, "nodeId"));
		String newProcedureName = requiredString(payload, "newProcedureName");
		Element source = state.element(elementId);
		if (source == null) return RefactorDraft.failed(elementNotFound(elementId));
		if (!source.type().equals("procedure")) return RefactorDraft.failed(diagnostic("PROCEDURE_ELEMENT_REQUIRED",
				"diagnostic.procedure_element_required", "The requested element is not a Procedure.", "/elementId", elementId));
		ProcedureIr ir = PROCEDURES.read(source.values(), elementId);
		Map<UUID, ProcedureIr.Node> nodes = ir.nodeIndex();
		ProcedureIr.Node root = nodes.get(nodeId);
		if (root == null) return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_NODE_NOT_FOUND",
				"diagnostic.procedure_refactor_node_not_found", "The selected Procedure node no longer exists.",
				"/nodeId", elementId));
		if (root.unknown() || root.type().equals("event_trigger") || !root.kind().equals("statement"))
			return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_NODE_UNSUPPORTED",
					"diagnostic.procedure_refactor_node_unsupported",
					"Only supported statement nodes can be extracted into a reusable Procedure.", "/nodeId", elementId));

		LinkedHashSet<UUID> closure = new LinkedHashSet<>();
		collectProcedureExtraction(nodes, nodeId, false, closure);
		if (closure.stream().map(nodes::get).anyMatch(node -> node == null || node.unknown()
				|| node.type().equals("event_trigger") || node.type().equals("controls_flow_statements")
				|| node.type().startsWith("return_")))
			return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_CONTROL_FLOW_UNSAFE",
					"diagnostic.procedure_refactor_control_flow_unsafe",
					"The selected graph contains control flow that cannot be safely moved into another Procedure.",
					"/nodeId", elementId));
		for (ProcedureIr.Node candidate : ir.nodes()) {
			if (closure.contains(candidate.id())) continue;
			for (UUID target : candidate.inputs().values()) {
				if (closure.contains(target) && !target.equals(nodeId))
					return RefactorDraft.failed(sharedExtractionDiagnostic(elementId));
			}
			if (candidate.next() != null && closure.contains(candidate.next()) && !candidate.next().equals(nodeId))
				return RefactorDraft.failed(sharedExtractionDiagnostic(elementId));
		}

		Map<UUID, UUID> clonedIds = new LinkedHashMap<>();
		for (UUID id : closure) clonedIds.put(id, extractedNodeId(elementId, nodeId, newProcedureName, id));
		List<ProcedureIr.Node> extractedNodes = new ArrayList<>();
		UUID triggerId = UUID.nameUUIDFromBytes(("procedure-extract-trigger\n" + elementId + "\n" + nodeId + "\n"
				+ newProcedureName).getBytes(StandardCharsets.UTF_8));
		JsonObject triggerFields = new JsonObject();
		triggerFields.addProperty("trigger", "no_ext_trigger");
		extractedNodes.add(new ProcedureIr.Node(triggerId, "event_trigger", "statement", 40, 40, triggerFields,
				Map.of(), clonedIds.get(nodeId), false, ""));
		for (UUID id : closure) {
			ProcedureIr.Node original = nodes.get(id);
			Map<String, UUID> inputs = new LinkedHashMap<>();
			original.inputs().forEach((name, target) -> {
				if (clonedIds.containsKey(target)) inputs.put(name, clonedIds.get(target));
			});
			UUID next = !id.equals(nodeId) && original.next() != null && clonedIds.containsKey(original.next())
					? clonedIds.get(original.next()) : null;
			extractedNodes.add(new ProcedureIr.Node(clonedIds.get(id), original.type(), original.kind(),
					original.x() + 120, original.y(), original.fields(), inputs, next, false, ""));
		}
		ProcedureIr extracted = PROCEDURES.applyEdits(new ProcedureIr(ProcedureIr.SCHEMA_VERSION, "no_ext_trigger",
				extractedNodes, List.of(), new JsonObject()), new JsonArray());
		List<ProcedureIr.ValidationIssue> extractedIssues = procedureIssues(extracted);
		if (extractedIssues.stream().anyMatch(ProcedureIr.ValidationIssue::error))
			return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_EXTRACT_INVALID",
					"diagnostic.procedure_refactor_extract_invalid", "The extracted Procedure graph is not valid.",
					"/nodeId", elementId));

		JsonObject initialValues = new JsonObject();
		initialValues.add("procedureIr", PROCEDURES.toJson(extracted));
		initialValues.addProperty("procedurexml", PROCEDURES.toBlocklyXml(extracted));
		initialValues.addProperty("displayName", displayName(newProcedureName));
		JsonObject createPayload = new JsonObject();
		createPayload.addProperty("elementType", "procedure");
		createPayload.addProperty("name", newProcedureName);
		createPayload.add("initialValues", initialValues);

		JsonArray edits = new JsonArray();
		JsonObject replacementFields = new JsonObject();
		replacementFields.addProperty("procedureId", newProcedureName);
		replacementFields.addProperty("procedure", newProcedureName);
		JsonObject replacement = new JsonObject();
		replacement.addProperty("id", nodeId.toString());
		replacement.addProperty("type", "call_procedure");
		replacement.addProperty("kind", "statement");
		replacement.addProperty("x", root.x());
		replacement.addProperty("y", root.y());
		replacement.add("fields", replacementFields);
		replacement.add("inputs", new JsonObject());
		if (root.next() == null) replacement.add("next", JsonNull.INSTANCE);
		else replacement.addProperty("next", root.next().toString());
		replacement.addProperty("unknown", false);
		JsonObject replace = new JsonObject();
		replace.addProperty("operation", "replace_node");
		replace.addProperty("nodeId", nodeId.toString());
		replace.add("node", replacement);
		edits.add(replace);
		for (UUID id : closure) {
			if (id.equals(nodeId)) continue;
			JsonObject remove = new JsonObject();
			remove.addProperty("operation", "delete_node");
			remove.addProperty("nodeId", id.toString());
			edits.add(remove);
		}
		JsonObject updatePayload = new JsonObject();
		updatePayload.addProperty("elementId", elementId.toString());
		updatePayload.add("edits", edits);

		JsonArray operations = new JsonArray();
		operations.add(planStep("create_mod_element", createPayload));
		operations.add(planStep("update_procedure", updatePayload));
		return RefactorDraft.success(operations);
	}

	private RefactorDraft replaceProcedureResourceTarget(WorkspaceState state, JsonObject payload) {
		String sourceTarget = requiredString(payload, "sourceResource");
		String targetTarget = requiredString(payload, "targetResource");
		if (sourceTarget.equals(targetTarget)) return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_TARGET_UNCHANGED",
				"diagnostic.procedure_refactor_target_unchanged", "Source and target resources must be different.",
				"/targetResource", null));
		JsonArray operations = new JsonArray();
		int replacements = 0;
		for (Element element : state.elements()) {
			if (!element.type().equals("procedure")) continue;
			ProcedureIr ir = PROCEDURES.read(element.values(), element.id());
			JsonArray edits = new JsonArray();
			for (ProcedureIr.Node node : ir.nodes()) {
				if (!node.type().equals("mcitem_all") && !node.type().equals("mcitem_allblocks")) continue;
				if (!sourceTarget.equals(string(node.fields(), "value", ""))) continue;
				JsonObject fields = node.fields().deepCopy();
				fields.addProperty("value", targetTarget);
				JsonObject edit = new JsonObject();
				edit.addProperty("operation", "update_node");
				edit.addProperty("nodeId", node.id().toString());
				edit.add("fields", fields);
				edits.add(edit);
				replacements++;
			}
			if (edits.isEmpty()) continue;
			JsonObject updatePayload = new JsonObject();
			updatePayload.addProperty("elementId", element.id().toString());
			updatePayload.add("edits", edits);
			operations.add(planStep("update_procedure", updatePayload));
		}
		if (replacements == 0) return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_NO_MATCHES",
				"diagnostic.procedure_refactor_no_matches", "No Procedure resource references match the selected source.",
				"/sourceResource", null));
		if (operations.size() > 100) return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_TOO_LARGE",
				"diagnostic.procedure_refactor_too_large", "The refactor affects more than 100 Procedures; narrow the operation.",
				"/sourceResource", null));
		return RefactorDraft.success(operations);
	}

	private RefactorDraft replaceProcedureCallTarget(WorkspaceState state, JsonObject payload) {
		UUID sourceId = UUID.fromString(requiredString(payload, "sourceProcedureId"));
		UUID targetId = UUID.fromString(requiredString(payload, "targetProcedureId"));
		if (sourceId.equals(targetId)) return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_TARGET_UNCHANGED",
				"diagnostic.procedure_refactor_target_unchanged", "Source and target Procedures must be different.",
				"/targetProcedureId", targetId));
		Element source = state.element(sourceId);
		Element target = state.element(targetId);
		if (source == null || !source.type().equals("procedure") || target == null || !target.type().equals("procedure"))
			return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_PROCEDURE_REQUIRED",
					"diagnostic.procedure_refactor_procedure_required",
					"Both the source and replacement targets must be Procedures.", "/sourceProcedureId", null));
		Set<String> sourceIdentities = new LinkedHashSet<>();
		sourceIdentities.add(source.id().toString());
		if (source.name() != null && !source.name().isBlank()) sourceIdentities.add(source.name());
		if (source.displayName() != null && !source.displayName().isBlank()) sourceIdentities.add(source.displayName());
		Map<String, UUID> procedureIdentities = new LinkedHashMap<>();
		for (Element element : state.elements()) {
			if (!element.type().equals("procedure")) continue;
			procedureIdentities.put(element.id().toString(), element.id());
			if (element.name() != null && !element.name().isBlank()) procedureIdentities.put(element.name(), element.id());
			if (element.displayName() != null && !element.displayName().isBlank())
				procedureIdentities.put(element.displayName(), element.id());
		}
		JsonArray operations = new JsonArray();
		int replacements = 0;
		Map<UUID, Set<UUID>> callGraph = new LinkedHashMap<>();
		Set<UUID> modifiedCallers = new LinkedHashSet<>();
		for (Element element : state.elements()) {
			if (!element.type().equals("procedure")) continue;
			ProcedureIr ir = PROCEDURES.read(element.values(), element.id());
			JsonArray edits = new JsonArray();
			Set<UUID> outgoing = new LinkedHashSet<>();
			for (ProcedureIr.Node node : ir.nodes()) {
				if (!node.type().equals("call_procedure")) continue;
				String currentTarget = string(node.fields(), "procedureId", string(node.fields(), "procedure", ""));
				UUID resolvedTarget = procedureIdentities.get(currentTarget);
				if (!sourceIdentities.contains(currentTarget)) {
					if (resolvedTarget != null) outgoing.add(resolvedTarget);
					continue;
				}
				outgoing.add(targetId);
				modifiedCallers.add(element.id());
				JsonObject fields = node.fields().deepCopy();
				fields.addProperty("procedureId", target.id().toString());
				fields.addProperty("procedure", target.name());
				JsonObject edit = new JsonObject();
				edit.addProperty("operation", "update_node");
				edit.addProperty("nodeId", node.id().toString());
				edit.add("fields", fields);
				edits.add(edit);
				replacements++;
			}
			callGraph.put(element.id(), outgoing);
			if (edits.isEmpty()) continue;
			JsonObject updatePayload = new JsonObject();
			updatePayload.addProperty("elementId", element.id().toString());
			updatePayload.add("edits", edits);
			operations.add(planStep("update_procedure", updatePayload));
		}
		if (replacements == 0) return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_NO_MATCHES",
				"diagnostic.procedure_refactor_no_matches", "No Procedure calls reference the selected source Procedure.",
				"/sourceProcedureId", sourceId));
		if (operations.size() > 100) return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_TOO_LARGE",
				"diagnostic.procedure_refactor_too_large", "The refactor affects more than 100 Procedures; narrow the operation.",
				"/sourceProcedureId", sourceId));
		for (UUID caller : modifiedCallers) {
			if (reachesProcedure(callGraph, targetId, caller, new HashSet<>()))
				return RefactorDraft.failed(diagnostic("PROCEDURE_REFACTOR_CALL_CYCLE",
						"diagnostic.procedure_refactor_call_cycle",
						"The replacement would introduce a circular Procedure call dependency.",
						"/targetProcedureId", targetId));
		}
		return RefactorDraft.success(operations);
	}

	private static boolean reachesProcedure(Map<UUID, Set<UUID>> graph, UUID current, UUID target, Set<UUID> visited) {
		if (current.equals(target)) return true;
		if (!visited.add(current)) return false;
		for (UUID next : graph.getOrDefault(current, Set.of()))
			if (reachesProcedure(graph, next, target, visited)) return true;
		return false;
	}

	private void collectProcedureExtraction(Map<UUID, ProcedureIr.Node> nodes, UUID nodeId, boolean includeNext,
			LinkedHashSet<UUID> target) {
		if (!target.add(nodeId)) return;
		ProcedureIr.Node node = nodes.get(nodeId);
		if (node == null) return;
		for (UUID input : node.inputs().values()) collectProcedureExtraction(nodes, input, true, target);
		if (includeNext && node.next() != null) collectProcedureExtraction(nodes, node.next(), true, target);
	}

	private static UUID extractedNodeId(UUID elementId, UUID rootId, String newProcedureName, UUID originalId) {
		return UUID.nameUUIDFromBytes(("procedure-extract-node\n" + elementId + "\n" + rootId + "\n"
				+ newProcedureName + "\n" + originalId).getBytes(StandardCharsets.UTF_8));
	}

	private static JsonObject planStep(String operation, JsonObject payload) {
		JsonObject step = new JsonObject();
		step.addProperty("operation", operation);
		step.add("payload", payload);
		return step;
	}

	private Diagnostic sharedExtractionDiagnostic(UUID elementId) {
		return diagnostic("PROCEDURE_REFACTOR_SHARED_SUBGRAPH",
				"diagnostic.procedure_refactor_shared_subgraph",
				"The selected graph shares child nodes with code outside the extraction boundary.", "/nodeId", elementId);
	}

	private QueryResult previewRegistryRename(Query query, WorkspaceState state) {
		UUID entryId = UUID.fromString(requiredString(query.payload(), "entryId"));
		String newName = requiredString(query.payload(), "newName");
		RegistryLocation location = findRegistryEntry(state.registries(), entryId);
		if (location == null)
			return queryFailure(query, state.revision(), registryEntryNotFound(entryId));
		Diagnostic validation = validateRegistryName(location.registry(), location.entry(), newName,
				state.registries(), entryId);
		if (validation != null) return queryFailure(query, state.revision(), validation);
		for (Element element : state.elements()) {
			if (!element.type().equals("procedure")) continue;
			JsonObject rewritten = element.values().deepCopy();
			if (!rewriteRegistryReferences(rewritten, location.registry(), entryId.toString(), registryName(location.registry(), location.entry()), newName, "")) continue;
			var preservation = ProcedureFieldContract.structuredEditIssue(element.values());
			if (preservation != null) return queryFailure(query, state.revision(), blockFieldDiagnostic(element.id(), preservation));
		}
		JsonObject data = new JsonObject();
		data.addProperty("entryId", entryId.toString());
		data.addProperty("registry", location.registry());
		data.addProperty("oldName", registryName(location.registry(), location.entry()));
		data.addProperty("newName", newName);
		JsonObject impacted = references.projection(state, entryId.toString());
		data.add("references", impacted);
		data.addProperty("impactedElementCount", distinctReferenceSources(impacted));
		data.addProperty("canApply", true);
		return querySuccess(query, state.revision(), data);
	}

	private CommandOutcome mutateRegistry(Command command, RequestContext context) {
		RecoveryPoint recoveryPoint;
		try {
			recoveryPoint = registryRecoveryPoint(command, context);
		} catch (LocalHistoryException exception) {
			return automationRecoveryFailed(command, exception);
		}
		TransactionResult<RegistryMutation> transaction = store.transact(command.workspaceId(),
				command.expectedRevision(), state -> {
			WorkspaceState before = state.copy();
			JsonObject registries = state.registries();
			RegistryEdit edit;
			try {
				edit = switch (command.operation()) {
					case CREATE_REGISTRY_ENTRY -> createRegistryEntry(command.payload(), registries);
					case UPDATE_REGISTRY_ENTRY -> updateRegistryEntry(command.payload(), registries);
					case DELETE_REGISTRY_ENTRY -> deleteRegistryEntry(command.payload(), registries, state);
					case RENAME_REGISTRY_ENTRY -> renameRegistryEntry(command.payload(), registries, state);
					default -> throw new IllegalArgumentException("Unsupported registry mutation");
				};
			} catch (RegistryValidationException exception) {
				return Decision.abort(RegistryMutation.rejected(exception.diagnostic()));
			} catch (RuntimeException exception) {
				return Decision.abort(RegistryMutation.rejected(invalidPayload(exception.getMessage())));
			}
			state.replaceRegistries(registries);
			Diagnostic persistenceFailure = persistWorkspaceData(before, state, command);
			if (persistenceFailure != null)
				return Decision.abort(RegistryMutation.rejected(persistenceFailure));
			return Decision.commit(RegistryMutation.success(edit.entry(), state.nextEventSequence(), edit.data()),
					edit.changedPaths());
		});
		return registryMutationOutcome(command, transaction, recoveryPoint);
	}

	private RegistryEdit createRegistryEntry(JsonObject payload, JsonObject registries) {
		String registry = requiredRegistry(payload);
		if (!payload.has("entry") || !payload.get("entry").isJsonObject())
			throw new IllegalArgumentException("entry is required");
		JsonObject entry = payload.getAsJsonObject("entry").deepCopy();
		UUID entryId = ids.get();
		entry.addProperty("id", entryId.toString());
		entry.addProperty("kind", registryKind(registry));
		String name = registryName(registry, entry);
		Diagnostic validation = validateRegistryName(registry, entry, name, registries, null);
		if (validation != null) throw new RegistryValidationException(validation);
		if (registry.equals("variables")) {
			if (!entry.has("dataType")) entry.addProperty("dataType", "number");
			if (!entry.has("scope")) entry.addProperty("scope", "global");
		} else if (registry.equals("tags")) {
			if (!entry.has("namespace")) entry.addProperty("namespace", "mod");
			if (!entry.has("category")) entry.addProperty("category", "items");
			if (!entry.has("members")) entry.add("members", new JsonArray());
		} else if (registry.equals("sounds")) {
			if (!entry.has("category")) entry.addProperty("category", "neutral");
			Diagnostic sound = validateSoundEntry(entry);
			if (sound != null) throw new RegistryValidationException(sound);
		} else if (!entry.has("translations")) entry.add("translations", new JsonObject());
		entry.add("support", registrySupport("supported", "REGISTRY_ENTRY_SUPPORTED"));
		registries.getAsJsonArray(registry).add(entry);
		JsonObject data = new JsonObject();
		data.add("entry", entry.deepCopy());
		return new RegistryEdit(entry, data, List.of("/registries/" + registry + "/" + entryId));
	}

	private RegistryEdit updateRegistryEntry(JsonObject payload, JsonObject registries) {
		UUID entryId = UUID.fromString(requiredString(payload, "entryId"));
		RegistryLocation location = findRegistryEntry(registries, entryId);
		if (location == null) throw new RegistryValidationException(registryEntryNotFound(entryId));
		JsonArray changes = payload.has("changes") && payload.get("changes").isJsonArray()
				? payload.getAsJsonArray("changes") : new JsonArray();
		if (changes.isEmpty()) throw new IllegalArgumentException("changes must not be empty");
		JsonObject entry = location.entry().deepCopy();
		for (JsonElement raw : changes) {
			JsonObject change = raw.getAsJsonObject();
			String path = requiredString(change, "path");
			if (path.equals("/id") || path.equals("/kind"))
				throw new IllegalArgumentException("Stable registry identity fields cannot be changed");
			JsonPointerPatch.set(entry, path, change.has("value") ? change.get("value") : JsonNull.INSTANCE);
		}
		String name = registryName(location.registry(), entry);
		Diagnostic validation = validateRegistryName(location.registry(), entry, name, registries, entryId);
		if (validation != null) throw new RegistryValidationException(validation);
		if (location.registry().equals("sounds") && (validation = validateSoundEntry(entry)) != null)
			throw new RegistryValidationException(validation);
		location.entries().set(location.index(), entry);
		JsonObject data = new JsonObject();
		data.add("entry", entry.deepCopy());
		return new RegistryEdit(entry, data, List.of("/registries/" + location.registry() + "/" + entryId));
	}

	private RegistryEdit deleteRegistryEntry(JsonObject payload, JsonObject registries, WorkspaceState state) {
		UUID entryId = UUID.fromString(requiredString(payload, "entryId"));
		RegistryLocation location = findRegistryEntry(registries, entryId);
		if (location == null) throw new RegistryValidationException(registryEntryNotFound(entryId));
		JsonObject impacted = references.projection(state, entryId.toString());
		boolean force = payload.has("force") && payload.get("force").getAsBoolean();
		if (impacted.getAsJsonArray("edges").size() > 0 && !force)
			throw new RegistryValidationException(diagnostic("REGISTRY_ENTRY_IN_USE",
					"diagnostic.registry_entry_in_use", "The registry entry is still referenced.",
					"/entryId", null));
		JsonObject removed = location.entry().deepCopy();
		location.entries().remove(location.index());
		JsonObject data = new JsonObject();
		data.addProperty("entryId", entryId.toString());
		data.add("references", impacted);
		return new RegistryEdit(removed, data, List.of("/registries/" + location.registry() + "/" + entryId));
	}

	private RegistryEdit renameRegistryEntry(JsonObject payload, JsonObject registries, WorkspaceState state) {
		UUID entryId = UUID.fromString(requiredString(payload, "entryId"));
		String newName = requiredString(payload, "newName");
		RegistryLocation location = findRegistryEntry(registries, entryId);
		if (location == null) throw new RegistryValidationException(registryEntryNotFound(entryId));
		Diagnostic validation = validateRegistryName(location.registry(), location.entry(), newName, registries, entryId);
		if (validation != null) throw new RegistryValidationException(validation);
		String oldName = registryName(location.registry(), location.entry());
		JsonObject renamed = location.entry().deepCopy();
		renamed.addProperty(location.registry().equals("languageKeys") ? "key" : "name", newName);
		location.entries().set(location.index(), renamed);
		JsonArray changedElements = new JsonArray();
		for (Element element : state.elements()) {
			JsonObject values = element.values().deepCopy();
			if (!rewriteRegistryReferences(values, location.registry(), entryId.toString(), oldName, newName, ""))
				continue;
			if (element.type().equals("procedure") && values.has("procedureIr")) {
				var preservation = ProcedureFieldContract.structuredEditIssue(element.values());
				if (preservation != null) throw new RegistryValidationException(blockFieldDiagnostic(element.id(), preservation));
				ProcedureIr rewritten = PROCEDURES.applyEdits(PROCEDURES.read(values, element.id()), new JsonArray());
				values.add("procedureIr", PROCEDURES.toJson(rewritten));
				values.addProperty("procedurexml", PROCEDURES.toBlocklyXml(rewritten));
				ProcedureFieldContract.refreshAliases(values);
			}
			state.replaceElement(new Element(element.id(), element.type(), element.name(), element.displayName(),
					element.state(), element.ownership(), clock.instant(), values));
			changedElements.add(element.id().toString());
		}
		JsonObject data = new JsonObject();
		data.add("entry", renamed.deepCopy());
		data.addProperty("oldName", oldName);
		data.add("changedElementIds", changedElements);
		List<String> paths = new ArrayList<>();
		paths.add("/registries/" + location.registry() + "/" + entryId);
		changedElements.forEach(raw -> paths.add(elementPath(UUID.fromString(raw.getAsString()))));
		return new RegistryEdit(renamed, data, List.copyOf(paths));
	}

	private JsonObject procedureProjection(WorkspaceState state, Element element, ProcedureIr ir,
			RequestContext context) {
		JsonObject projection = new JsonObject();
		projection.add("element", elementSummary(element));
		projection.addProperty("baseRevision", state.revision());
		projection.addProperty("readOnly", context.permission() == PermissionProfile.READ_ONLY
				|| element.ownership().equals("manual") || ProcedureFieldContract.structuredEditIssue(element.values()) != null);
		projection.add("ir", PROCEDURES.toJson(ir));
		projection.add("nodeCatalog", procedureNodeCatalog(state));
		projection.add("triggerCatalog", mutations.procedureTriggerCatalog());
		projection.add("symbols", procedureSymbols(state, ir));
		projection.addProperty("sourcePreview", PROCEDURES.sourcePreview(ir));
		projection.addProperty("sourceOwnership", element.ownership());
		projection.add("sourceManagement", sourceManagementProjection(element, context));
		projection.add("references", references.projection(state, element.id().toString()));
		projection.add("relationships", procedureRelationships(state, element.id()));
		return projection;
	}

	private JsonObject procedureRelationships(WorkspaceState state, UUID elementId) {
		JsonObject graph = references.projection(state, "");
		JsonArray inbound = new JsonArray();
		JsonArray outbound = new JsonArray();
		Map<String, Integer> byKind = new LinkedHashMap<>();
		for (JsonElement raw : graph.getAsJsonArray("edges")) {
			JsonObject edge = raw.getAsJsonObject();
			String sourceId = string(edge, "sourceId", "");
			String targetId = edge.has("targetId") && !edge.get("targetId").isJsonNull()
					? edge.get("targetId").getAsString() : "";
			boolean incoming = targetId.equals(elementId.toString());
			boolean outgoing = sourceId.equals(elementId.toString());
			if (!incoming && !outgoing) continue;
			String kind = string(edge, "kind", "reference");
			byKind.merge(kind, 1, Integer::sum);
			if (incoming) {
				JsonObject relation = edge.deepCopy();
				relation.addProperty("direction", "inbound");
				inbound.add(relation);
			}
			if (outgoing) {
				JsonObject relation = edge.deepCopy();
				relation.addProperty("direction", "outbound");
				outbound.add(relation);
			}
		}
		JsonObject kinds = new JsonObject();
		byKind.forEach(kinds::addProperty);
		JsonObject stats = new JsonObject();
		stats.addProperty("inboundCount", inbound.size());
		stats.addProperty("outboundCount", outbound.size());
		stats.addProperty("totalCount", inbound.size() + outbound.size());
		stats.add("byKind", kinds);
		JsonObject result = new JsonObject();
		result.add("inbound", inbound);
		result.add("outbound", outbound);
		result.add("stats", stats);
		return result;
	}

	private JsonObject procedureSymbols(WorkspaceState state, ProcedureIr ir) {
		JsonArray variables = new JsonArray();
		JsonArray resources = new JsonArray();
		JsonArray calls = new JsonArray();
		JsonArray availableVariables = new JsonArray();
		JsonArray availableProcedures = new JsonArray();
		Map<String, JsonObject> registryVariables = new LinkedHashMap<>();
		Map<String, Element> procedureIdentities = new LinkedHashMap<>();
		for (JsonElement raw : state.registries().getAsJsonArray("variables")) {
			JsonObject entry = raw.getAsJsonObject();
			String name = string(entry, "name", "");
			if (!name.isBlank()) registryVariables.put(name, entry);
			JsonObject available = new JsonObject();
			available.addProperty("id", string(entry, "id", ""));
			available.addProperty("name", name);
			available.addProperty("dataType", string(entry, "dataType", "unknown"));
			available.addProperty("scope", string(entry, "scope", "global"));
			availableVariables.add(available);
		}
		for (Element element : state.elements()) {
			if (!element.type().equals("procedure")) continue;
			procedureIdentities.put(element.id().toString(), element);
			procedureIdentities.put(element.name(), element);
			procedureIdentities.put(element.displayName(), element);
			JsonObject available = new JsonObject();
			available.addProperty("id", element.id().toString());
			available.addProperty("name", element.name());
			available.addProperty("displayName", element.displayName());
			availableProcedures.add(available);
		}
		for (ProcedureIr.Node node : ir.nodes()) {
			switch (node.type()) {
				case "variables_get_number" -> variables.add(procedureVariableSymbol(node, "read", registryVariables));
				case "variables_set_number" -> variables.add(procedureVariableSymbol(node, "write", registryVariables));
				case "mcitem_all" -> {
					JsonObject resource = new JsonObject();
					resource.addProperty("nodeId", node.id().toString());
					resource.addProperty("kind", "item");
					resource.addProperty("target", string(node.fields(), "value", ""));
					resources.add(resource);
				}
				case "call_procedure" -> {
					JsonObject call = new JsonObject();
					String rawTarget = string(node.fields(), "procedureId", string(node.fields(), "procedure", ""));
					Element resolved = procedureIdentities.get(rawTarget);
					call.addProperty("nodeId", node.id().toString());
					call.addProperty("target", rawTarget);
					if (resolved == null) {
						call.add("targetId", JsonNull.INSTANCE);
						call.addProperty("targetName", rawTarget);
					} else {
						call.addProperty("targetId", resolved.id().toString());
						call.addProperty("targetName", resolved.name());
					}
					calls.add(call);
				}
				default -> {
				}
			}
		}
		JsonObject symbols = new JsonObject();
		symbols.add("variables", variables);
		symbols.add("availableVariables", availableVariables);
		symbols.add("availableProcedures", availableProcedures);
		symbols.add("resources", resources);
		symbols.add("calls", calls);
		JsonObject stats = new JsonObject();
		stats.addProperty("variableCount", variables.size());
		stats.addProperty("resourceCount", resources.size());
		stats.addProperty("callCount", calls.size());
		symbols.add("stats", stats);
		return symbols;
	}

	private JsonObject procedureVariableSymbol(ProcedureIr.Node node, String access, Map<String, JsonObject> registryVariables) {
		JsonObject variable = new JsonObject();
		String name = string(node.fields(), "VAR", "");
		variable.addProperty("nodeId", node.id().toString());
		variable.addProperty("name", name);
		variable.addProperty("access", access);
		JsonObject registry = registryVariables.get(name);
		if (registry == null) {
			variable.add("registryEntryId", JsonNull.INSTANCE);
			variable.add("dataType", JsonNull.INSTANCE);
			variable.add("scope", JsonNull.INSTANCE);
		} else {
			variable.addProperty("registryEntryId", string(registry, "id", ""));
			variable.addProperty("dataType", string(registry, "dataType", "unknown"));
			variable.addProperty("scope", string(registry, "scope", "global"));
		}
		return variable;
	}

	private JsonArray procedureNodeCatalog(WorkspaceState state) {
		JsonArray catalog = new JsonArray();
		procedureNode(catalog, "controls_if", "control", "条件", "statement", true, null);
		procedureNode(catalog, "controls_repeat_ext", "control", "重复循环", "statement", true, null);
		procedureNode(catalog, "controls_while", "control", "条件循环", "statement", true, null);
		procedureNode(catalog, "math_number", "value", "数值", "number", true, null);
		procedureNode(catalog, "math_binary_ops", "value", "数值运算", "number", true, null);
		procedureNode(catalog, "text", "value", "文本", "string", true, null);
		procedureNode(catalog, "logic_boolean", "value", "布尔值", "logic", true, null);
		procedureNode(catalog, "logic_binary_ops", "value", "布尔运算", "logic", true, null);
		procedureNode(catalog, "variables_get_number", "variable", "读取变量", "number", true, null);
		procedureNode(catalog, "variables_set_number", "variable", "设置变量", "statement", true, null);
		procedureNode(catalog, "entity_from_deps", "context", "上下文实体", "entity", true, null);
		procedureNode(catalog, "coord_x", "context", "上下文 X", "number", true, null);
		procedureNode(catalog, "coord_y", "context", "上下文 Y", "number", true, null);
		procedureNode(catalog, "coord_z", "context", "上下文 Z", "number", true, null);
		procedureNode(catalog, "mcitem_all", "context", "物品引用", "itemstack", true, null);
		procedureNode(catalog, "call_procedure", "procedure", "调用 Procedure", "statement", true, null);
		boolean javaGenerator = !state.generator().has("loader")
				|| !List.of("resource_pack", "data_pack").contains(state.generator().get("loader").getAsString());
		procedureNode(catalog, "return_number", "procedure", "返回数值", "statement", javaGenerator,
				javaGenerator ? null : "PROCEDURE_RETURN_UNSUPPORTED");
		return catalog;
	}

	private void procedureNode(JsonArray target, String type, String category, String label, String output,
			boolean available, String reasonCode) {
		JsonObject node = new JsonObject();
		node.addProperty("type", type);
		node.addProperty("category", category);
		node.add("label", localized("procedure.node." + type, label));
		node.addProperty("output", output);
		node.addProperty("availability", available ? "available" : "unavailable");
		if (reasonCode == null) node.add("reasonCode", JsonNull.INSTANCE); else node.addProperty("reasonCode", reasonCode);
		target.add(node);
	}

	private List<ProcedureIr.ValidationIssue> procedureIssues(ProcedureIr ir) {
		List<ProcedureIr.ValidationIssue> issues = new ArrayList<>(PROCEDURES.validate(ir));
		issues.addAll(mutations.procedureContextIssues(ir));
		return List.copyOf(issues);
	}

	private List<Diagnostic> procedureDiagnostics(UUID elementId, List<ProcedureIr.ValidationIssue> issues) {
		List<Diagnostic> diagnostics = new ArrayList<>();
		for (ProcedureIr.ValidationIssue issue : issues) {
			String path = elementPath(elementId) + "/procedureIr";
			if (issue.nodeId() != null) path += "/nodes/" + issue.nodeId();
			if (issue.port() != null) path += "/ports/" + issue.port();
			JsonObject args = new JsonObject();
			if (issue.nodeId() != null) args.addProperty("nodeId", issue.nodeId().toString());
			if (issue.port() != null) args.addProperty("port", issue.port());
			List<ActionHint> actions;
			if (issue.nodeId() != null) {
				JsonObject payload = new JsonObject();
				payload.addProperty("nodeId", issue.nodeId().toString());
				if (issue.port() != null) payload.addProperty("port", issue.port());
				actions = List.of(new ActionHint("open_procedure_node",
						LocalizedText.of("action.open_procedure_node", "Locate node"), "open_procedure_node",
						issue.nodeId().toString(), payload));
			} else {
				actions = List.of(new ActionHint("open_procedure_element",
						LocalizedText.of("action.open_element", "Open element"), "open_field", null));
			}
			diagnostics.add(new Diagnostic(issue.code(), issue.error() ? UiCore.Severity.ERROR : UiCore.Severity.WARNING,
					LocalizedText.of("diagnostic." + issue.code().toLowerCase(Locale.ROOT), issue.message(), args),
					path, elementId, true, actions));
		}
		return List.copyOf(diagnostics);
	}

	/** Read-only fixed-workspace host extension; no new UI-Core operation or authority is introduced. */
	public JsonObject observeTaskInputs(UUID workspaceId, List<UUID> taskIds) throws java.io.IOException {
		if (taskIds.size() > 8) throw new IllegalArgumentException("Select at most eight task references");
		store.read(workspaceId).orElseThrow(() -> new IllegalArgumentException("Workspace not found"));
		Path root = workspaceRoot(workspaceId);
		if (root == null) throw new IllegalStateException("The workspace input location is unavailable");
		List<JsonObject> observations = new ArrayList<>();
		for (UUID id : new LinkedHashSet<>(taskIds)) {
			JsonObject task = tasks.find(workspaceId, id).orElseGet(() -> {
				JsonObject missing = new JsonObject(); missing.addProperty("id", id.toString()); missing.addProperty("state", "unavailable"); return missing;
			});
			observations.add(task);
		}
		return dev.copperbench.generator.WorkspaceTaskInputIdentity.observe(root, workspaceId, observations, clock);
	}

	private QueryResult task(Query query, WorkspaceState state) {
		UUID taskId = UUID.fromString(requiredString(query.payload(), "taskId"));
		long afterLogSequence = query.payload().has("afterLogSequence")
				? requiredLong(query.payload(), "afterLogSequence") : 0;
		JsonObject task = tasks.find(state.id(), taskId).orElse(null);
		if (task == null)
			return queryFailure(query, state.revision(), diagnostic("TASK_NOT_FOUND", "diagnostic.task_not_found",
					"The requested task does not exist.", "/taskId", null));
		JsonObject projection = new JsonObject();
		projection.add("task", task);
		projection.add("logs", GSON.toJsonTree(tasks.logsAfter(state.id(), taskId, afterLogSequence)));
		projection.add("diagnostics", taskDiagnosticProjection(tasks.diagnostics(state.id(), taskId)));
		if (query.payload().has("sourcePath")) {
			String sourcePath = requiredString(query.payload(), "sourcePath");
			JsonObject source = tasks.sourcePreview(state.id(), taskId, sourcePath).orElse(null);
			if (source == null)
				return queryFailure(query, state.revision(), diagnostic("TASK_SOURCE_NOT_FOUND",
						"diagnostic.task_source_not_found", "The requested task source preview is not available.",
						"/sourcePath", null));
			projection.add("source", source);
		}
		return querySuccess(query, state.revision(), projection);
	}

	private static JsonArray taskDiagnosticProjection(List<JsonObject> diagnostics) {
		JsonArray result = new JsonArray();
		for (JsonObject diagnostic : diagnostics) {
			JsonObject copy = diagnostic.deepCopy();
			// v1.0 requires an explicit unknown location. Older stored observations may have lost JSON nulls.
			if (!copy.has("path")) copy.add("path", JsonNull.INSTANCE);
			result.add(copy);
		}
		return result;
	}

	private void flattenFields(JsonObject object, String base, JsonArray target, boolean readOnly, String elementType,
			WorkspaceState state) {
		for (String key : object.keySet()) {
			JsonElement value = object.get(key);
			String path = base + "/" + key.replace("~", "~0").replace("/", "~1");
			if (value.isJsonObject())
				flattenFields(value.getAsJsonObject(), path, target, readOnly, elementType, state);
			else
				target.add(editorField(path, displayName(key), value, readOnly, elementType, state));
		}
	}

	private JsonObject editorField(String path, String label, Object value, boolean readOnly, String elementType,
			WorkspaceState state) {
		JsonObject field = new JsonObject();
		field.addProperty("path", path);
		field.add("label", localized("field." + path.substring(path.lastIndexOf('/') + 1), label));
		String fieldName = editorFieldName(path);
		String normalizedFieldName = fieldName.toLowerCase(Locale.ROOT);
		Field reflectedField = stage12Field(elementType, fieldName);
		if ((ElementFieldContract.supports(elementType) || elementType.equals("block")
                && tracks.requiresPreview(optionalString(state.generator(), "id"))) && reflectedField != null)
			field.add("inputSchema", PreviewElementFields.inputSchema(optionalString(state.generator(), "id"), reflectedField));
		String control = value instanceof JsonElement element && element.isJsonArray() ? "json" : "text";
		if (reflectedField != null && Collection.class.isAssignableFrom(reflectedField.getType())) control = "json";
		if (isElementReferenceListField(elementType, fieldName)) control = "element_reference_list";
		if (structuredCollectionItem(reflectedField) != null) control = "structured_list";
		if (fieldName.equals("code") || fieldName.equals("description") || fieldName.equals("triggerxml"))
			control = "textarea";
		if (isResourceReferenceField(normalizedFieldName) || isResourceReferenceStorage(reflectedField))
			control = "resource_reference";
		if (isProcedureReferenceField(normalizedFieldName) || isProcedureReferenceStorage(reflectedField))
			control = "procedure_reference";
		if (isElementReferenceField(elementType, fieldName)) control = "element_reference";
		if (reflectedField != null && (reflectedField.isAnnotationPresent(LimitedOptions.class)
				|| reflectedField.getType().isEnum() || reflectedField.getType().getSimpleName().equals("GenerationStep")))
			control = "select";
		if ((elementType.equals("tool") && Set.of("renderType", "blockingRenderType").contains(fieldName))
				|| (elementType.equals("armor") && fieldName.endsWith("ItemRenderType"))) control = "select";
		if (fieldName.equals("type") || fieldName.equals("frame") || fieldName.equals("toolType") && !elementType.equals("item")
				|| fieldName.equals("rarity") || fieldName.equals("sentiment") || fieldName.equals("priority")
				|| fieldName.equals("entityType") || (elementType.equals("livingentity")
				&& Set.of("bossBarColor", "bossBarType", "mobBehaviourType", "mobCreatureType", "aiBase")
						.contains(fieldName)) || (elementType.equals("biome")
				&& Set.of("vanillaTreeType", "treeType", "villageType", "oceanRuinType", "spawnRuinedPortal")
						.contains(fieldName)) || (elementType.equals("dimension")
				&& Set.of("worldGenType", "defaultEffects", "skyType", "igniterRarity").contains(fieldName)))
			control = "select";
		if (value instanceof JsonElement element && element.isJsonPrimitive()
				&& element.getAsJsonPrimitive().isBoolean()) control = "toggle";
		if (value instanceof JsonElement element && element.isJsonPrimitive()
				&& element.getAsJsonPrimitive().isNumber() && !control.equals("select"))
			control = "number";
		if (reflectedField != null && value instanceof JsonElement element && element.isJsonNull()) {
			Class<?> javaType = reflectedField.getType();
			if (javaType == boolean.class || javaType == Boolean.class) control = "toggle";
			else if (javaType.isPrimitive() && javaType != char.class && javaType != boolean.class
					|| Number.class.isAssignableFrom(javaType)) {
				if (!control.equals("select")) control = "number";
			}
		}
        if (field.has("inputSchema") && field.getAsJsonObject("inputSchema").has("enum")) control = "select";
		field.addProperty("control", control);
		boolean required = elementType.equals("livingentity")
				&& Set.of("mobName", "mobLabel", "mobModelName", "mobModelTexture").contains(fieldName);
		required |= elementType.equals("biome") && Set.of("groundBlock", "undergroundBlock").contains(fieldName);
		required |= elementType.equals("dimension")
				&& Set.of("biomesInDimension", "worldGenType", "mainFillerBlock", "fluidBlock").contains(fieldName);
		field.addProperty("required", required);
		field.addProperty("readOnly", readOnly || elementType.equals("block") && (!BlockFieldContract.writable(path)
                || !PreviewElementFields.writable(optionalString(state.generator(), "id"), elementType, fieldName)));
		if (!elementType.equals("block")) {
			String rootField = path.replaceFirst("^/fields/", "/").split("/", -1)[1];
			Field fallbackField = stage12Field(elementType, rootField);
			boolean mapped = ElementMappingSupport.fields(elementType).contains(rootField)
					|| !ElementMappingSupport.specialized(elementType) && fallbackField != null
					&& !java.lang.reflect.Modifier.isTransient(fallbackField.getModifiers())
					&& !java.lang.reflect.Modifier.isStatic(fallbackField.getModifiers())
					&& !java.lang.reflect.Modifier.isFinal(fallbackField.getModifiers());
			mapped &= PreviewElementFields.writable(optionalString(state.generator(), "id"), elementType, rootField);
			field.addProperty("readOnly", readOnly || !mapped || rootField.equals("name") && !Set.of("function", "loottable").contains(elementType)
                    || elementType.equals("function") && rootField.equals("namespace") && tracks.requiresPreview(optionalString(state.generator(), "id"))
                    || elementType.equals("code") && rootField.equals("sourceFingerprints"));
			if (!mapped) field.addProperty("writeSupport", "preserved_read_only");
		}
		if (value instanceof JsonElement element)
			field.add("value", element.deepCopy());
		else
			field.addProperty("value", String.valueOf(value));
		JsonArray options = new JsonArray();
        if (field.has("inputSchema") && field.getAsJsonObject("inputSchema").has("enum")
                && (reflectedField == null || !reflectedField.isAnnotationPresent(LimitedOptions.class))) {
            for (var choice : field.getAsJsonObject("inputSchema").getAsJsonArray("enum"))
                options.add(fieldOption(choice.getAsString(), choice.getAsString()));
        }

		if (reflectedField != null && reflectedField.isAnnotationPresent(LimitedOptions.class)) {
			String[] limited = reflectedField.getAnnotation(LimitedOptions.class).value();
			for (int index = 0; index < limited.length; index++) {
				if (reflectedField.getType() == int.class || reflectedField.getType() == Integer.class)
					options.add(fieldOption(index, limited[index]));
				else
					options.add(fieldOption(limited[index], limited[index]));
			}
		} else if (reflectedField != null && reflectedField.getType().isEnum()) {
			for (Object option : reflectedField.getType().getEnumConstants())
				options.add(fieldOption(enumName(option), enumName(option)));
		} else if (reflectedField != null && reflectedField.getType().getSimpleName().equals("GenerationStep")) {
			for (String option : List.of("RAW_GENERATION", "LAKES", "LOCAL_MODIFICATIONS", "UNDERGROUND_STRUCTURES",
					"SURFACE_STRUCTURES", "STRONGHOLDS", "UNDERGROUND_ORES", "UNDERGROUND_DECORATION",
					"FLUID_SPRINGS", "VEGETAL_DECORATION", "TOP_LAYER_MODIFICATION"))
				options.add(fieldOption(option, option));
		} else if ((elementType.equals("tool") && Set.of("renderType", "blockingRenderType").contains(fieldName))
				|| (elementType.equals("armor") && fieldName.endsWith("ItemRenderType"))) {
			options.add(fieldOption(0, "Built-in model"));
			options.add(fieldOption(1, "JSON model"));
			options.add(fieldOption(2, "OBJ model"));
		} else if (elementType.equals("gui") && fieldName.equals("type")) {
			options.add(fieldOption(0, "Without slots"));
			options.add(fieldOption(1, "With slots"));
		} else if (fieldName.equals("frame")) {
			options.add(fieldOption("task", "Task"));
			options.add(fieldOption("goal", "Goal"));
			options.add(fieldOption("challenge", "Challenge"));
		} else if (fieldName.equals("type")) {
			List<String> typeOptions = switch (elementType) {
				case "command" -> List.of("STANDARD", "SINGLEPLAYER_ONLY", "MULTIPLAYER_ONLY", "CLIENTSIDE");
				case "gamerule" -> List.of("Number", "Logic");
				default -> List.of("Generic", "Block", "Entity", "Chest", "Fishing", "Advancement reward", "Gift", "Archaeology");
			};
			for (String option : typeOptions) options.add(fieldOption(option, option));
		} else if (fieldName.equals("toolType") && !elementType.equals("item")) {
			for (String option : List.of("Pickaxe", "Axe", "Shovel", "Hoe", "Sword", "MultiTool"))
				options.add(fieldOption(option, option));
		} else if (fieldName.equals("rarity")) {
			for (String option : List.of("COMMON", "UNCOMMON", "RARE", "EPIC")) options.add(fieldOption(option, option));
		} else if (fieldName.equals("sentiment")) {
			for (String option : List.of("POSITIVE", "NEUTRAL", "NEGATIVE")) options.add(fieldOption(option, option));
		} else if (fieldName.equals("priority")) {
			for (String option : List.of("NORMAL", "HIGH", "HIGHEST", "LOW", "LOWEST")) options.add(fieldOption(option, option));
		} else if (fieldName.equals("entityType")) {
			for (String option : List.of("Boat", "ChestBoat", "Raft", "ChestRaft")) options.add(fieldOption(option, option));
		} else if (elementType.equals("livingentity") && fieldName.equals("bossBarColor")) {
			for (String option : List.of("PINK", "BLUE", "RED", "GREEN", "YELLOW", "PURPLE", "WHITE"))
				options.add(fieldOption(option, option));
		} else if (elementType.equals("livingentity") && fieldName.equals("bossBarType")) {
			for (String option : List.of("PROGRESS", "NOTCHED_6", "NOTCHED_10", "NOTCHED_12", "NOTCHED_20"))
				options.add(fieldOption(option, option));
		} else if (elementType.equals("livingentity") && fieldName.equals("mobBehaviourType")) {
			for (String option : List.of("Mob", "Creature", "Raider")) options.add(fieldOption(option, option));
		} else if (elementType.equals("livingentity") && fieldName.equals("mobCreatureType")) {
			for (String option : List.of("UNDEFINED", "UNDEAD", "ARTHROPOD", "ILLAGER", "WATER"))
				options.add(fieldOption(option, option));
		} else if (elementType.equals("livingentity") && fieldName.equals("aiBase")) {
			for (String option : List.of("(none)", "Bat", "Blaze", "Chicken", "Cow", "Creeper", "Enderman", "Horse",
					"IronGolem", "MagmaCube", "Ocelot", "Pig", "Skeleton", "Slime", "Spider", "Squid",
					"Villager", "Witch", "Wolf", "Zombie")) options.add(fieldOption(option, option));
		} else if (elementType.equals("biome") && fieldName.equals("vanillaTreeType")) {
			for (String option : List.of("Default", "Big trees", "Birch trees", "Savanna trees", "Mega pine trees",
					"Mega spruce trees")) options.add(fieldOption(option, option));
		} else if (elementType.equals("biome") && fieldName.equals("treeType")) {
			options.add(fieldOption(0, "Vanilla trees"));
			options.add(fieldOption(1, "Custom trees"));
		} else if (elementType.equals("biome") && fieldName.equals("villageType")) {
			for (String option : List.of("none", "desert", "plains", "savanna", "snowy", "taiga"))
				options.add(fieldOption(option, option));
		} else if (elementType.equals("biome") && fieldName.equals("oceanRuinType")) {
			for (String option : List.of("NONE", "COLD", "WARM")) options.add(fieldOption(option, option));
		} else if (elementType.equals("biome") && fieldName.equals("spawnRuinedPortal")) {
			for (String option : List.of("NONE", "STANDARD", "DESERT", "JUNGLE", "SWAMP", "MOUNTAIN", "OCEAN", "NETHER"))
				options.add(fieldOption(option, option));
		} else if (elementType.equals("dimension") && fieldName.equals("worldGenType")) {
			for (String option : List.of("Normal world gen", "Nether like gen", "End like gen"))
				options.add(fieldOption(option, option));
		} else if (elementType.equals("dimension") && fieldName.equals("defaultEffects")) {
			for (String option : List.of("overworld", "the_nether", "the_end")) options.add(fieldOption(option, option));
		} else if (elementType.equals("dimension") && fieldName.equals("skyType")) {
			for (String option : List.of("NORMAL", "NONE", "END")) options.add(fieldOption(option, option));
		} else if (elementType.equals("dimension") && fieldName.equals("igniterRarity")) {
			for (String option : List.of("COMMON", "UNCOMMON", "RARE", "EPIC")) options.add(fieldOption(option, option));
		} else if (control.equals("element_reference_list")) {
			List<String> referenceTypes = elementType.equals("recipe") && tracks.requiresPreview(optionalString(state.generator(), "id"))
                    ? List.of("item", "block") : elementReferenceTypes(elementType, fieldName);
			if (referenceTypes.contains("biome"))
				for (String tag : List.of("#is_overworld", "#is_nether", "#is_end")) options.add(fieldOption(tag, tag));
			state.elements().stream()
					.filter(candidate -> referenceTypes.isEmpty() || referenceTypes.contains(candidate.type()))
					.sorted(Comparator.comparing(Element::displayName, String.CASE_INSENSITIVE_ORDER))
					.forEach(candidate -> options.add(fieldOption("CUSTOM:" + candidate.name(),
							candidate.displayName() + " · biome")));
		} else if (control.equals("element_reference")) {
			for (String vanilla : elementType.equals("recipe") && tracks.requiresPreview(optionalString(state.generator(), "id"))
                    ? PreviewElementFields.RECIPE_ITEMS.stream().sorted().toList() : elementReferenceDefaults(fieldName)) options.add(fieldOption(vanilla, vanilla));
			List<String> referenceTypes = elementType.equals("recipe") && tracks.requiresPreview(optionalString(state.generator(), "id"))
                    ? List.of("item", "block") : elementReferenceTypes(elementType, fieldName);
			state.elements().stream()
					.filter(candidate -> referenceTypes.isEmpty() || referenceTypes.contains(candidate.type()))
					.sorted(Comparator.comparing(Element::displayName, String.CASE_INSENSITIVE_ORDER))
					.forEach(candidate -> options.add(fieldOption("CUSTOM:" + referenceInternalName(candidate),
							candidate.displayName() + " · " + candidate.type())));
		} else if (control.equals("procedure_reference")) {
			state.elements().stream()
					.filter(candidate -> candidate.type().equals("procedure") || candidate.type().equals("function"))
					.sorted(Comparator.comparing(Element::displayName, String.CASE_INSENSITIVE_ORDER))
					.forEach(candidate -> options.add(fieldOption(candidate.name(),
							candidate.displayName() + " · " + candidate.type())));
		}
		if (field.has("inputSchema") && field.getAsJsonObject("inputSchema").has("enum")) {
            var allowed = field.getAsJsonObject("inputSchema").getAsJsonArray("enum").asList();
            for (int index = options.size() - 1; index >= 0; index--)
                if (!allowed.contains(options.get(index).getAsJsonObject().get("value"))) options.remove(index);
        }
        field.add("options", options);
		List<String> referenceTypes = elementType.equals("recipe") && tracks.requiresPreview(optionalString(state.generator(), "id"))
                    ? List.of("item", "block") : elementReferenceTypes(elementType, fieldName);
		if (!referenceTypes.isEmpty()) field.add("referenceTypes", GSON.toJsonTree(referenceTypes));
		if (reflectedField != null && reflectedField.isAnnotationPresent(TextureReference.class))
			field.addProperty("resourceType", reflectedField.getAnnotation(TextureReference.class).value().getID());
		if (control.equals("structured_list") && reflectedField != null) {
			JsonArray itemFields = structuredItemFields(reflectedField, readOnly, state);
			field.add("itemFields", itemFields);
			JsonObject itemTemplate = new JsonObject();
			for (JsonElement rawItemField : itemFields) {
				JsonObject itemField = rawItemField.getAsJsonObject();
				String itemPath = itemField.get("path").getAsString();
				String itemName = editorFieldName(itemPath);
				itemTemplate.add(itemName, itemField.get("value").deepCopy());
			}
			field.add("itemTemplate", itemTemplate);
		}
		JsonObject constraints = editorConstraints(elementType, fieldName);
        if (constraints != null && field.has("inputSchema") && tracks.requiresPreview(optionalString(state.generator(), "id"))) {
            JsonObject schema = field.getAsJsonObject("inputSchema");
            if (schema.has("minimum")) constraints.add("min", schema.get("minimum"));
            if (schema.has("maximum")) constraints.add("max", schema.get("maximum"));
        }
		if (constraints != null) field.add("constraints", constraints);
		JsonObject condition = conditionalMetadata(elementType, fieldName);
		if (condition != null) field.add("condition", condition);
		field.add("diagnostics", new JsonArray());
		return field;
	}

	private static String editorFieldName(String path) {
		return path.substring(path.lastIndexOf('/') + 1).replace("~1", "/").replace("~0", "~");
	}

	private static boolean isResourceReferenceField(String fieldName) {
		String field = fieldName.toLowerCase(Locale.ROOT);
		return field.equals("icon") || field.contains("texture") || field.contains("sound") || field.contains("music")
				|| field.contains("font") || field.equals("basetexture") || field.equals("armortexturefile");
	}

	private static boolean isProcedureReferenceField(String fieldName) {
		String field = fieldName.toLowerCase(Locale.ROOT);
		return field.equals("parent") || field.equals("rewardfunction") || field.startsWith("on")
				|| field.startsWith("when") || field.endsWith("condition") || field.equals("breatheunderwater")
				|| field.equals("pushedbyfluids") || field.equals("visualscale") || field.equals("boundingboxscale")
				|| field.equals("solidboundingbox") || field.equals("vibrationsensitivityradius");
	}

	private static boolean isResourceReferenceStorage(Field field) {
		return field != null && !Collection.class.isAssignableFrom(field.getType()) && (field.isAnnotationPresent(TextureReference.class)
				|| field.getType().getSimpleName().equals("Sound"));
	}

	private static boolean isProcedureReferenceStorage(Field field) {
		return field != null && field.getType().getSimpleName().endsWith("Procedure");
	}

	private static List<String> elementReferenceTypes(String elementType, String fieldName) {
		Field field = stage12Field(elementType, fieldName);
		if (field != null) {
			Class<?> collectionItem = simpleReferenceCollectionItem(field);
			if (collectionItem != null) {
				List<String> accepted = acceptedReferenceTypes(field);
				if (!accepted.isEmpty()) return accepted;
				return switch (collectionItem.getSimpleName()) {
					case "MItemBlock" -> List.of("block", "item", "armor", "tool", "plant", "fluid", "specialentity");
					case "BiomeEntry" -> List.of("biome");
					case "EnchantmentEntry" -> List.of("enchantment");
					case "EntityEntry" -> List.of("livingentity", "specialentity");
					case "FluidEntry" -> List.of("fluid");
					case "TabEntry" -> List.of("tab");
					default -> List.of();
				};
			}
			if (field.getType().getSimpleName().equals("ProfessionEntry")) return List.of("villagerprofession");
			if (field.getType().getSimpleName().equals("MItemBlock"))
				return List.of("block", "item", "armor", "tool", "plant", "fluid", "specialentity");
			if (field.isAnnotationPresent(ModElementReference.class)) {
				List<String> accepted = acceptedReferenceTypes(field);
				if (!accepted.isEmpty()) return accepted;
				if (fieldName.toLowerCase(Locale.ROOT).contains("biome")) return List.of("biome");
			}
		}
		if (elementType.equals("dimension") && Set.of("biomesInDimension", "biomesInDimensionCaves").contains(fieldName))
			return List.of("biome");
		if (isElementReferenceField(elementType, fieldName)) return List.of("block", "plant", "fluid");
		return List.of();
	}

	private static List<String> acceptedReferenceTypes(Field field) {
		ModElementReference reference = field == null ? null : field.getAnnotation(ModElementReference.class);
		if (reference == null) return List.of();
		List<String> accepted = new ArrayList<>();
		for (Class<?> acceptedType : reference.acceptedTypes()) {
			String type = stage12TypeForStorageClass(acceptedType);
			if (type != null && !accepted.contains(type)) accepted.add(type);
		}
		return List.copyOf(accepted);
	}

	private JsonArray structuredItemFields(Field collectionField, boolean readOnly, WorkspaceState state) {
		JsonArray fields = new JsonArray();
		Class<?> itemClass = structuredCollectionItem(collectionField);
		if (itemClass == null) return fields;
		for (Field reflected : itemClass.getFields()) {
			if (Modifier.isStatic(reflected.getModifiers()) || reflected.isSynthetic()) continue;
			fields.add(structuredItemField(reflected, readOnly, state));
		}
		return fields;
	}

	private JsonObject structuredItemField(Field reflected, boolean readOnly, WorkspaceState state) {
		String name = reflected.getName();
		JsonObject field = new JsonObject();
		field.addProperty("path", "/" + name);
		field.add("label", localized("field." + name, displayName(name)));
		String control = "text";
		Class<?> type = reflected.getType();
		if (Collection.class.isAssignableFrom(type)) control = "json";
		if (type == boolean.class || type == Boolean.class) control = "toggle";
		if (reflected.isAnnotationPresent(Numeric.class) || (type.isPrimitive() && type != boolean.class && type != char.class)
				|| Number.class.isAssignableFrom(type)) control = "number";
		if (reflected.isAnnotationPresent(LimitedOptions.class) || type.isEnum()) control = "select";
		if (isReflectedElementReference(reflected)) control = "element_reference";
		if (isResourceReferenceStorage(reflected)) control = "resource_reference";
		if (isProcedureReferenceStorage(reflected)) control = "procedure_reference";
		field.addProperty("control", control);
		field.addProperty("required", false);
		field.addProperty("readOnly", readOnly);
		field.add("value", structuredItemDefault(reflected));
		JsonArray options = new JsonArray();
		if (reflected.isAnnotationPresent(LimitedOptions.class)) {
			String[] limited = reflected.getAnnotation(LimitedOptions.class).value();
			for (int index = 0; index < limited.length; index++) {
				if (type == int.class || type == Integer.class) options.add(fieldOption(index, limited[index]));
				else options.add(fieldOption(limited[index], limited[index]));
			}
		} else if (type.isEnum()) {
			for (Object option : type.getEnumConstants()) options.add(fieldOption(enumName(option), enumName(option)));
		}
		List<String> referenceTypes = reflectedReferenceTypes(reflected);
		if (reflected.isAnnotationPresent(TextureReference.class))
			field.addProperty("resourceType", reflected.getAnnotation(TextureReference.class).value().getID());
		if (control.equals("element_reference")) {
			state.elements().stream()
					.filter(candidate -> referenceTypes.isEmpty() || referenceTypes.contains(candidate.type()))
					.sorted(Comparator.comparing(Element::displayName, String.CASE_INSENSITIVE_ORDER))
					.forEach(candidate -> options.add(fieldOption("CUSTOM:" + candidate.name(),
							candidate.displayName() + " �� " + candidate.type())));
		} else if (control.equals("procedure_reference")) {
			state.elements().stream()
					.filter(candidate -> candidate.type().equals("procedure") || candidate.type().equals("function"))
					.sorted(Comparator.comparing(Element::displayName, String.CASE_INSENSITIVE_ORDER))
					.forEach(candidate -> options.add(fieldOption(candidate.name(),
							candidate.displayName() + " �� " + candidate.type())));
		}
		field.add("options", options);
		if (!referenceTypes.isEmpty()) field.add("referenceTypes", GSON.toJsonTree(referenceTypes));
		if (reflected.isAnnotationPresent(Numeric.class)) {
			Numeric numeric = reflected.getAnnotation(Numeric.class);
			JsonObject constraints = new JsonObject();
			constraints.addProperty("min", numeric.min());
			constraints.addProperty("max", numeric.max());
			constraints.addProperty("step", numeric.step());
			field.add("constraints", constraints);
		}
		if (reflected.isAnnotationPresent(NonNullIf.class)) {
			JsonObject condition = new JsonObject();
			condition.addProperty("operator", "any_truthy");
			JsonArray paths = new JsonArray();
			for (String dependency : reflected.getAnnotation(NonNullIf.class).value()) paths.add("/" + dependency);
			condition.add("paths", paths);
			field.add("condition", condition);
		}
		field.add("diagnostics", new JsonArray());
		return field;
	}

	private static boolean isReflectedElementReference(Field field) {
		return field != null && !Collection.class.isAssignableFrom(field.getType())
				&& (field.getType().getSimpleName().equals("MItemBlock")
				|| field.getType().getSimpleName().equals("ProfessionEntry")
				|| field.isAnnotationPresent(ModElementReference.class));
	}

	private static List<String> reflectedReferenceTypes(Field field) {
		if (field == null) return List.of();
		if (field.getType().getSimpleName().equals("ProfessionEntry")) return List.of("villagerprofession");
		if (field.getType().getSimpleName().equals("MItemBlock"))
			return List.of("block", "item", "armor", "tool", "plant", "fluid", "specialentity");
		return acceptedReferenceTypes(field);
	}

	private static JsonElement structuredItemDefault(Field field) {
		if (field.isAnnotationPresent(Numeric.class))
			return new JsonPrimitive(field.getAnnotation(Numeric.class).init());
		Class<?> type = field.getType();
		if (type == boolean.class || type == Boolean.class) return new JsonPrimitive(false);
		if (type == byte.class || type == short.class || type == int.class || type == long.class
				|| type == float.class || type == double.class || Number.class.isAssignableFrom(type)) return new JsonPrimitive(0);
		if (field.isAnnotationPresent(LimitedOptions.class)) {
			String[] options = field.getAnnotation(LimitedOptions.class).value();
			if (options.length > 0) return new JsonPrimitive(options[0]);
		}
		if (type == String.class) return new JsonPrimitive("");
		if (Collection.class.isAssignableFrom(type)) return new JsonArray();
		if (type.isEnum() && type.getEnumConstants().length > 0) return new JsonPrimitive(enumName(type.getEnumConstants()[0]));
		return JsonNull.INSTANCE;
	}

	private static String enumName(Object value) {
		return value instanceof Enum<?> enumValue ? enumValue.name() : String.valueOf(value);
	}

	private static String stage12TypeForStorageClass(Class<?> type) {
		return switch (type.getSimpleName()) {
			case "Armor" -> "armor";
			case "ArmorTrim" -> "armortrim";
			case "Attribute" -> "attribute";
			case "BannerPattern" -> "bannerpattern";
			case "Biome" -> "biome";
			case "Block" -> "block";
			case "Command" -> "command";
			case "CustomElement" -> "code";
			case "DamageType" -> "damagetype";
			case "Dimension" -> "dimension";
			case "Enchantment" -> "enchantment";
			case "Feature" -> "feature";
			case "Fluid" -> "fluid";
			case "GameRule" -> "gamerule";
			case "GUI" -> "gui";
			case "Item" -> "item";
			case "ItemExtension" -> "itemextension";
			case "KeyBinding" -> "keybind";
			case "LivingEntity" -> "livingentity";
			case "Overlay" -> "overlay";
			case "Painting" -> "painting";
			case "Particle" -> "particle";
			case "Plant" -> "plant";
			case "Potion" -> "potion";
			case "PotionEffect" -> "potioneffect";
			case "Projectile" -> "projectile";
			case "SpecialEntity" -> "specialentity";
			case "Structure" -> "structure";
			case "Tab" -> "tab";
			case "Tool" -> "tool";
			case "VillagerProfession" -> "villagerprofession";
			case "VillagerTrade" -> "villagertrade";
			default -> null;
		};
	}

	private JsonObject editorConstraints(String elementType, String fieldName) {
		Field reflected = stage12Field(elementType, fieldName);
		if (reflected != null && reflected.isAnnotationPresent(Numeric.class)) {
			return FieldInputProjection.constraints(reflected);
		}
		double[] constraint = switch (elementType) {
			case "livingentity" -> switch (fieldName) {
				case "modelWidth", "modelHeight", "modelShadowSize" -> new double[] { 0, 16, 0.1 };
				case "mountedYOffset" -> new double[] { -1024, 1024, 0.1 };
				case "attackStrength" -> new double[] { 0, 10000, 1 };
				case "attackKnockback", "knockbackResistance" -> new double[] { 0, 1000, 0.1 };
				case "movementSpeed" -> new double[] { 0, 50, 0.1 };
				case "stepHeight" -> new double[] { 0, 255, 0.1 };
				case "armorBaseValue" -> new double[] { 0, 100, 0.1 };
				case "trackingRange" -> new double[] { 0, 2048, 1 };
				case "followRange", "health", "rangedAttackInterval" -> new double[] { 0, 1024, 1 };
				case "xpAmount" -> new double[] { 0, 100000, 1 };
				case "inventorySize" -> new double[] { 0, 256, 1 };
				case "inventoryStackSize" -> new double[] { 1, 1024, 1 };
				case "rangedAttackRadius" -> new double[] { 0, 1024, 0.1 };
				case "spawningProbability" -> new double[] { 1, 1000, 1 };
				case "minNumberOfMobsPerGroup", "maxNumberOfMobsPerGroup" -> new double[] { 1, 128, 1 };
				default -> null;
			};
			case "biome" -> switch (fieldName) {
				case "moodSoundDelay" -> new double[] { 1, 30000, 1 };
				case "particlesProbability" -> new double[] { 0, 100, 0.1 };
				case "rainingPossibility" -> new double[] { 0, 1, 0.1 };
				case "temperature" -> new double[] { -1, 2, 0.1 };
				case "genDepthMin", "genDepthMax" -> new double[] { 0, 1.5, 0.0001 };
				case "treesPerChunk" -> new double[] { 0, 64, 1 };
				case "minHeight" -> new double[] { 0, 32, 1 };
				default -> null;
			};
			case "dimension" -> switch (fieldName) {
				case "seaLevel" -> new double[] { -1024, 1024, 1 };
				case "cloudHeight" -> new double[] { -2032, 2031, 16 };
				case "ambientLight" -> new double[] { 0, 1, 0.01 };
				case "fixedTimeValue" -> new double[] { 0, 24000, 1 };
				case "coordinateScale" -> new double[] { 0.01, 1000, 0.01 };
				case "minMonsterSpawnLightLimit", "maxMonsterSpawnLightLimit", "monsterSpawnBlockLightLimit",
						"portalLuminance" -> new double[] { 0, 15, 1 };
				default -> null;
			};
			case "gui" -> switch (fieldName) {
				case "width", "height" -> new double[] { 0, 512, 1 };
				default -> null;
			};
			default -> null;
		};
		if (constraint == null) return null;
		JsonObject constraints = new JsonObject();
		constraints.addProperty("min", constraint[0]);
		constraints.addProperty("max", constraint[1]);
		constraints.addProperty("step", constraint[2]);
		return constraints;
	}

    private String referenceInternalName(Element element) {
        String internalName = optionalString(mutations.elementIdentity(element), "internalName");
        return internalName == null || internalName.isBlank() ? element.name() : internalName;
    }

	private JsonObject fieldOption(String value, String label) {
		JsonObject option = new JsonObject();
		option.addProperty("value", value);
		JsonObject args = new JsonObject();
		args.addProperty("label", label);
		option.add("label", localized("field.option", label, args));
		option.addProperty("disabled", false);
		option.add("reason", JsonNull.INSTANCE);
		return option;
	}

	private JsonObject fieldOption(int value, String label) {
		JsonObject option = fieldOption(String.valueOf(value), label);
		option.addProperty("value", value);
		return option;
	}

	private JsonArray capabilities(RequestContext context, WorkspaceState state) {
		JsonArray capabilities = new JsonArray();
		if (tracks.requiresPreview(optionalString(state.generator(), "id"))) {
			for (String id : List.of("mod_elements.create", "workspace.build", "workspace.migrate_loader", "workspace.import_upstream", "assets.publish_batch")) {
				JsonObject item = capability(id, "unavailable");
				item.addProperty("reasonCode", "PREVIEW_NEGOTIATION_REQUIRED");
				item.add("message", localized("diagnostic.preview_negotiation_required", "Use negotiated preview capabilities for this target."));
				capabilities.add(item);
			}
			return capabilities;
		}
		if (GradleProjectOperations.KIND.equals(state.kind())) {
			for (String id : List.of("mod_elements.create", "workspace.build", "workspace.migrate_loader", "workspace.import_upstream", "assets.publish_batch")) {
				JsonObject item = capability(id, "unavailable");
				String code = switch (id) {
					case "workspace.build" -> GradleProjectOperations.supported(state) ? null : GradleProjectOperations.UNSUPPORTED;
					case "assets.publish_batch" -> GradleProjectOperations.TASKS_UNAVAILABLE;
					default -> GradleProjectOperations.UNAVAILABLE;
				};
				if (code == null) {
					item = capability(id, context.permission() == PermissionProfile.READ_ONLY ? "unavailable" : "available");
				} else {
					item.addProperty("reasonCode", code);
					item.add("message", UiCore.wireGson().toJsonTree(gradleProjectText(state, code)));
				}
				capabilities.add(item);
			}
			return capabilities;
		}
		capabilities.add(capability("mod_elements.create", context.permission() == PermissionProfile.READ_ONLY
				? "unavailable" : "available"));
		capabilities.add(capability("workspace.build", context.permission() == PermissionProfile.READ_ONLY
				? "unavailable" : "available"));
		capabilities.add(capability("workspace.migrate_loader", context.permission() == PermissionProfile.READ_ONLY
				? "unavailable" : "available"));
		capabilities.add(capability("workspace.import_upstream",
				context.permission() == PermissionProfile.FULL_ACCESS ? "available" : "unavailable"));
		capabilities.add(capability("assets.publish_batch", context.permission() == PermissionProfile.READ_ONLY
				? "unavailable" : "available"));
		return capabilities;
	}

	/** Why an adopted Gradle project refuses the operation (ADR-0020), or {@code null} when it is available. */
	private Diagnostic gradleProjectRefusal(WorkspaceState state, Operation operation) {
		String code = GradleProjectOperations.refusal(state, operation);
		return code == null ? null : new Diagnostic(code, UiCore.Severity.ERROR, gradleProjectText(state, code), null, null, true, List.of());
	}

	private static LocalizedText gradleProjectText(WorkspaceState state, String code) {
		if (code.equals(GradleProjectOperations.UNSUPPORTED)) {
			JsonObject args = new JsonObject();
			args.addProperty("reasons", String.join(" ", GradleProjectOperations.problems(state).stream()
					.map(problem -> problem.message()).toList()));
			return LocalizedText.of("diagnostic.gradle_project_unsupported",
					"Copperbench cannot build or test this project: {reasons}", args);
		}
		return code.equals(GradleProjectOperations.TASKS_UNAVAILABLE)
				? LocalizedText.of("diagnostic.gradle_project_tasks_unavailable",
						"This task is not available for adopted Gradle projects.")
				: LocalizedText.of("diagnostic.gradle_project_operation_unavailable",
						"An adopted Gradle project has no structured elements, registries or generator. Edit its source files instead.");
	}

	/** Identification results for an adopted project; {@code null} for every other workspace kind. */
	private static JsonObject gradleProject(WorkspaceState state) {
		if (!GradleProjectOperations.KIND.equals(state.kind())) return null;
		JsonObject document = state.upstreamDocument();
		JsonObject projection = document.has("gradleProject") && document.get("gradleProject").isJsonObject()
				? document.getAsJsonObject("gradleProject") : new JsonObject();
		JsonElement product = document.get("copperbench");
		projection.add("modId", product != null && product.isJsonObject() && product.getAsJsonObject().has("modId")
				? product.getAsJsonObject().get("modId") : JsonNull.INSTANCE);
		return projection;
	}

	private JsonObject capability(String id, String availability) {
		JsonObject capability = new JsonObject();
		capability.addProperty("id", id);
		capability.addProperty("availability", availability);
		if (availability.equals("available")) {
			capability.add("reasonCode", JsonNull.INSTANCE);
			capability.add("message", JsonNull.INSTANCE);
		} else {
			capability.addProperty("reasonCode", "PERMISSION_DENIED");
			capability.add("message", localized("capability.permission_denied", "Current permission is read only."));
		}
		capability.add("affectedPaths", new JsonArray());
		return capability;
	}

	private JsonObject elementSummary(Element element) {
		JsonObject summary = new JsonObject();
		summary.addProperty("id", element.id().toString());
		summary.addProperty("type", element.type());
		summary.addProperty("name", element.name());
		summary.addProperty("displayName", element.displayName());
		summary.addProperty("state", element.state());
		summary.addProperty("ownership", element.ownership());
		summary.addProperty("updatedAt", element.updatedAt().toString());
		summary.addProperty("firstParty", ElementCoverageCatalog.isFirstParty(element.type()));
		summary.add("diagnostics", counts());
		JsonObject identity = mutations.elementIdentity(element);
		if (!identity.isEmpty()) summary.add("identity", identity);
		return summary;
	}

	private JsonObject elementCounts(List<Element> elements) {
		JsonObject counts = new JsonObject();
		counts.addProperty("total", elements.size());
		for (String state : List.of("valid", "invalid", "draft", "unsupported"))
			counts.addProperty(state, elements.stream().filter(element -> element.state().equals(state)).count());
		return counts;
	}

	private static final String EMPTY_COMMAND_XML = "<xml xmlns=\"https://developers.google.com/blockly/xml\">"
			+ "<block type=\"args_start\" deletable=\"false\" x=\"40\" y=\"40\"></block></xml>";

	private JsonObject defaultElementValues(String type, String name, JsonObject supplied) {
		JsonObject values = supplied.deepCopy();
		if (supplied.has("fields") && supplied.get("fields").isJsonObject()) {
			for (String identity : supplied.getAsJsonObject("fields").keySet())
				if (!values.has(identity) && supplied.getAsJsonObject("fields").has(identity))
					values.add(identity, supplied.getAsJsonObject("fields").get(identity).deepCopy());
		}
		if (!values.has("displayName")) values.addProperty("displayName", displayName(name));
		// Every Stage 11 type gets a stable editable identity and description field. Type-specific
		// values supplied by an imported workspace are retained and rendered below these fields.
		if (!values.has("name")) values.addProperty("name", name);
		if (!values.has("description")) values.addProperty("description", "");
		switch (type) {
			case "item" -> {
				if (!values.has("texture")) values.addProperty("texture", "minecraft:barrier");
			}
			case "armor" -> {
				if (!values.has("enableHelmet")) values.addProperty("enableHelmet", true);
				if (!values.has("enableBody")) values.addProperty("enableBody", true);
				if (!values.has("enableLeggings")) values.addProperty("enableLeggings", true);
				if (!values.has("enableBoots")) values.addProperty("enableBoots", true);
			}
			case "tool" -> {
				if (!values.has("toolType")) values.addProperty("toolType", "Pickaxe");
				if (!values.has("customModelName")) values.addProperty("customModelName", "Normal");
				if (!values.has("blockingModelName")) values.addProperty("blockingModelName", "Normal");
				if (!values.has("efficiency")) values.addProperty("efficiency", 4.0);
				if (!values.has("attackSpeed")) values.addProperty("attackSpeed", 1.0);
				if (!values.has("usageCount")) values.addProperty("usageCount", 100);
			}
			case "itemextension" -> {
				if (!values.has("enableFuel")) values.addProperty("enableFuel", false);
				if (!values.has("hasDispenseBehavior")) values.addProperty("hasDispenseBehavior", false);
			}
			case "attribute" -> {
				if (!values.has("defaultValue")) values.addProperty("defaultValue", 0.0);
				if (!values.has("minValue")) values.addProperty("minValue", 0.0);
				if (!values.has("maxValue")) values.addProperty("maxValue", 1.0);
			}
			case "bannerpattern" -> {
				if (!values.has("requireItem")) values.addProperty("requireItem", true);
			}
			case "command" -> {
				if (!values.has("commandName")) values.addProperty("commandName", name);
				if (!values.has("type")) values.addProperty("type", "STANDARD");
				if (!values.has("permissionLevel")) values.addProperty("permissionLevel", "4");
				// A blank definition cannot be parsed by the generator; start from a command without arguments.
				if (!values.has("argsxml")) values.addProperty("argsxml", EMPTY_COMMAND_XML);
			}
			case "damagetype" -> {
				if (!values.has("normalDeathMessage")) values.addProperty("normalDeathMessage", " was hurt");
			}
			case "enchantment" -> {
				if (!values.has("isTreasureEnchantment")) values.addProperty("isTreasureEnchantment", false);
				if (!values.has("isCurse")) values.addProperty("isCurse", false);
			}
			case "gamerule" -> {
				if (!values.has("type")) values.addProperty("type", "Logic");
				if (!values.has("category")) values.addProperty("category", "MISC");
				if (!values.has("defaultValueLogic")) values.addProperty("defaultValueLogic", false);
			}
			case "painting" -> {
				if (!values.has("title")) values.addProperty("title", displayName(name));
				if (!values.has("author")) values.addProperty("author", "Copperbench");
			}
			case "particle" -> {
				if (!values.has("animate")) values.addProperty("animate", true);
				if (!values.has("fixedScale")) values.addProperty("fixedScale", false);
				// As in the particle editor; the templates read this value without a null check.
				if (!values.has("scale")) {
					JsonObject scale = new JsonObject();
					scale.addProperty("fixedValue", 1.0);
					values.add("scale", scale);
				}
			}
			case "potion" -> {
				if (!values.has("potionName")) values.addProperty("potionName", displayName(name));
				if (!values.has("effects")) values.add("effects", new JsonArray());
			}
			case "potioneffect" -> {
				if (!values.has("effectName")) values.addProperty("effectName", displayName(name));
				if (!values.has("isInstant")) values.addProperty("isInstant", false);
				// White, as in the potion effect editor; the templates require a color.
				if (!values.has("color")) {
					JsonObject color = new JsonObject();
					color.addProperty("value", -1);
					values.add("color", color);
				}
			}
			case "tab" -> {
				if (!values.has("showSearch")) values.addProperty("showSearch", false);
			}
			case "biome" -> {
				if (!values.has("groundBlock")) values.addProperty("groundBlock", "Blocks.GRASS");
				if (!values.has("undergroundBlock")) values.addProperty("undergroundBlock", "Blocks.DIRT#0");
				if (!values.has("spawnParticles")) values.addProperty("spawnParticles", false);
				if (!values.has("spawnInCaves")) values.addProperty("spawnInCaves", false);
			}
			case "dimension" -> {
				if (!values.has("biomesInDimension")) values.add("biomesInDimension", new JsonArray());
				if (!values.has("biomesInDimensionCaves")) values.add("biomesInDimensionCaves", new JsonArray());
				if (!values.has("worldGenType")) values.addProperty("worldGenType", "Normal world gen");
				if (!values.has("mainFillerBlock")) values.addProperty("mainFillerBlock", "Blocks.STONE#0");
				if (!values.has("fluidBlock")) values.addProperty("fluidBlock", "Blocks.WATER");
				if (!values.has("seaLevel")) values.addProperty("seaLevel", 63);
				if (!values.has("generateOreVeins")) values.addProperty("generateOreVeins", true);
				if (!values.has("generateAquifers")) values.addProperty("generateAquifers", true);
				if (!values.has("hasFixedTime")) values.addProperty("hasFixedTime", false);
				if (!values.has("fixedTimeValue")) values.addProperty("fixedTimeValue", 0);
				if (!values.has("enableCustomSkyboxTextures")) values.addProperty("enableCustomSkyboxTextures", false);
				if (!values.has("enableCustomSunMoonTextures")) values.addProperty("enableCustomSunMoonTextures", false);
				if (!values.has("enablePortal")) values.addProperty("enablePortal", false);
				if (!values.has("enableIgniter")) values.addProperty("enableIgniter", false);
			}
			case "feature" -> {
				if (!values.has("skipPlacement")) values.addProperty("skipPlacement", false);
			}
			case "fluid" -> {
				if (!values.has("bucketName")) values.addProperty("bucketName", displayName(name) + " Bucket");
				if (!values.has("generateBucket")) values.addProperty("generateBucket", true);
			}
			case "plant" -> {
				if (!values.has("renderType")) values.addProperty("renderType", 12);
				if (!values.has("plantType")) values.addProperty("plantType", "normal");
				if (!values.has("soundOnStep")) values.addProperty("soundOnStep", "PLANT");
				if (!values.has("colorOnMap")) values.addProperty("colorOnMap", "DEFAULT");
				if (!values.has("growapableSpawnType")) values.addProperty("growapableSpawnType", "Plains");
				if (!values.has("aiPathNodeType")) values.addProperty("aiPathNodeType", "DEFAULT");
				if (!values.has("customDrop")) values.addProperty("customDrop", "");
				// As in the plant editor; an absent int becomes 0, and a 0 drop amount generates an air-only loot table.
				if (!values.has("dropAmount")) values.addProperty("dropAmount", 1);
				if (!values.has("unbreakable")) values.addProperty("unbreakable", false);
			}
			case "structure" -> {
				if (!values.has("useStartHeight")) values.addProperty("useStartHeight", false);
			}
			case "livingentity" -> {
				if (!values.has("mobName")) values.addProperty("mobName", name);
				if (!values.has("mobLabel")) values.addProperty("mobLabel", displayName(name));
				if (!values.has("hasSpawnEgg")) values.addProperty("hasSpawnEgg", true);
				if (!values.has("isBoss")) values.addProperty("isBoss", false);
			}
			case "projectile" -> {
				if (!values.has("projectileItem")) values.addProperty("projectileItem", "Items.ARROW");
				if (!values.has("entityModel")) values.addProperty("entityModel", "Default");
				if (!values.has("customModelTexture")) values.addProperty("customModelTexture", "");
				if (!values.has("actionSound")) values.addProperty("actionSound", "");
				if (!values.has("power")) values.addProperty("power", 1.0);
				if (!values.has("damage")) values.addProperty("damage", 5.0);
				if (!values.has("knockback")) values.addProperty("knockback", 5);
				if (!values.has("disableGravity")) values.addProperty("disableGravity", false);
				if (!values.has("igniteFire")) values.addProperty("igniteFire", false);
				if (!values.has("disableDiscarding")) values.addProperty("disableDiscarding", false);
				if (!values.has("showParticles")) values.addProperty("showParticles", false);
			}
			case "gui" -> {
				if (!values.has("type")) values.addProperty("type", 0);
				if (!values.has("width")) values.addProperty("width", 176);
				if (!values.has("height")) values.addProperty("height", 166);
				if (!values.has("inventoryOffsetX")) values.addProperty("inventoryOffsetX", 0);
				if (!values.has("inventoryOffsetY")) values.addProperty("inventoryOffsetY", 0);
				if (!values.has("renderBgLayer")) values.addProperty("renderBgLayer", true);
				if (!values.has("doesPauseGame")) values.addProperty("doesPauseGame", false);
				if (!values.has("components")) values.add("components", new JsonArray());
			}
			case "armortrim" -> {
				if (!values.has("armorTextureFile")) values.addProperty("armorTextureFile", name);
			}
			case "keybind" -> {
				if (!values.has("keyBindingName")) values.addProperty("keyBindingName", displayName(name));
				if (!values.has("keyBindingCategoryKey")) values.addProperty("keyBindingCategoryKey", "misc");
				// The first choice of the keybind editor: no key until the player assigns one.
				if (!values.has("triggerKey")) values.addProperty("triggerKey", "NONE");
			}
			case "villagerprofession" -> {
				if (!values.has("displayName")) values.addProperty("displayName", displayName(name));
			}
			case "specialentity" -> {
				if (!values.has("name")) values.addProperty("name", name);
				if (!values.has("entityType")) values.addProperty("entityType", "Boat");
				if (!values.has("rarity")) values.addProperty("rarity", "COMMON");
			}
			case "overlay" -> {
				if (!values.has("priority")) values.addProperty("priority", "NORMAL");
				if (!values.has("baseTexture")) values.addProperty("baseTexture", "");
				if (!values.has("overlayTarget")) values.addProperty("overlayTarget", "Ingame");
				if (!values.has("displayCondition")) values.add("displayCondition", JsonNull.INSTANCE);
				if (!values.has("components")) values.add("components", new JsonArray());
				if (!values.has("gridSettings")) {
					JsonObject grid = new JsonObject();
					grid.addProperty("spacingX", 9);
					grid.addProperty("spacingY", 9);
					grid.addProperty("offsetX", 0);
					grid.addProperty("offsetY", 0);
					grid.addProperty("snapOnGrid", false);
					values.add("gridSettings", grid);
				}
			}
			case "villagertrade" -> {
				if (!values.has("villagerProfession")) values.addProperty("villagerProfession", "WANDERING_TRADER");
				if (!values.has("trades")) values.add("trades", new JsonArray());
			}
			case "code" -> {
				if (!values.has("code")) values.addProperty("code", "");
				if (!values.has("codeFiles")) values.add("codeFiles", new JsonArray());
			}
			case "function" -> {
				if (!values.has("name")) values.addProperty("name", name);
				if (!values.has("namespace")) values.addProperty("namespace", "mod");
				if (!values.has("code") && !values.has("commands"))
					values.addProperty("code", "# New Copperbench function\n");
			}
			case "loottable" -> {
				if (!values.has("name")) values.addProperty("name", name);
				if (!values.has("namespace")) values.addProperty("namespace", "mod");
				if (!values.has("type")) values.addProperty("type", "Generic");
				if (!values.has("pools")) values.add("pools", new JsonArray());
			}
			case "achievement" -> {
				if (!values.has("triggerxml")) values.addProperty("triggerxml", SpecializedFieldContract.DEFAULT_ADVANCEMENT_TRIGGER_XML);
				if (!values.has("title")) values.addProperty("title", displayName(name));
				if (!values.has("description")) values.addProperty("description", "");
				if (!values.has("icon")) values.addProperty("icon", "Blocks.STONE");
				if (!values.has("frame")) values.addProperty("frame", "task");
				if (!values.has("parent")) values.addProperty("parent", "ROOT");
				if (!values.has("showPopup")) values.addProperty("showPopup", true);
				if (!values.has("announceToChat")) values.addProperty("announceToChat", true);
				if (!values.has("rewardXP")) values.addProperty("rewardXP", 0);
				if (!values.has("rewardLoot")) values.add("rewardLoot", new JsonArray());
				if (!values.has("rewardRecipes")) values.add("rewardRecipes", new JsonArray());
			}
			default -> {
			}
		}
		return values;
	}

	private Diagnostic validateElementValues(UUID elementId, String elementType, JsonObject values) {
		List<Diagnostic> shapeIssues = ElementInputPreflight.shape(values, elementId);
		if (!shapeIssues.isEmpty()) return shapeIssues.getFirst();
		List<Diagnostic> requiredIssues = ElementInputPreflight.requiredValues(elementType, values, elementId);
		if (!requiredIssues.isEmpty()) return requiredIssues.getFirst();
		var creationIssue = ElementFieldContract.validateCreation(elementType, values);
		if (creationIssue != null) return blockFieldDiagnostic(elementId, creationIssue);
		if (elementType.equals("procedure")) {
			var issue = ProcedureFieldContract.validate(values);
			if (issue != null) return blockFieldDiagnostic(elementId, issue);
		}
		if (elementType.equals("code")) {
			var issue = CodeFieldContract.validate(values);
			if (issue != null) return blockFieldDiagnostic(elementId, issue);
		}
		if (elementType.equals("block")) {
			BlockFieldContract.Issue issue = BlockFieldContract.validate(values);
			if (issue != null) return blockFieldDiagnostic(elementId, issue);
		}
		if (!elementType.equals("block") && values.has("fields") && values.get("fields").isJsonObject()) {
			JsonObject fields = values.getAsJsonObject("fields");
			if (fields.has("hardness") && fields.get("hardness").isJsonPrimitive()
					&& fields.getAsJsonPrimitive("hardness").isNumber()) {
				double hardness = fields.get("hardness").getAsDouble();
				if (hardness < 0 || hardness > 100) {
					JsonObject args = new JsonObject();
					args.addProperty("min", 0);
					args.addProperty("max", 100);
					return diagnostic("FIELD_VALUE_OUT_OF_RANGE", "diagnostic.field_value_out_of_range",
							"Hardness must be between {min} and {max}.", args,
							elementPath(elementId) + "/fields/hardness", elementId);
				}
			}
		}
		Class<?> storageClass = stage12ConditionalValidationClass(elementType);
		if (storageClass != null) {
			for (Field reflected : storageClass.getFields()) {
				NonNullIf condition = reflected.getAnnotation(NonNullIf.class);
				if (condition == null) continue;
				String activeDependency = null;
				for (String dependency : condition.value()) {
					if (conditionExpressionMatches(values, dependency)) {
						activeDependency = dependency;
						break;
					}
				}
				if (activeDependency == null || !missingConditionalValue(values.get(reflected.getName()))) continue;
				JsonObject args = new JsonObject();
				args.addProperty("field", reflected.getName());
				args.addProperty("condition", activeDependency);
				String path = elementId == null ? "/initialValues/" + reflected.getName()
						: elementPath(elementId) + "/" + reflected.getName();
				return diagnostic("FIELD_REQUIRED_BY_CONDITION", "diagnostic.field_required_by_condition",
						"{field} is required when {condition} is enabled.", args, path, elementId);
			}
		}
		if (elementType.equals("plant")) {
			JsonObject effective = BlockFieldContract.merged(values);
			JsonElement renderType = effective.get("renderType");
			if (renderType != null && renderType.isJsonPrimitive() && renderType.getAsJsonPrimitive().isNumber()
					&& Set.of(12, 14).contains(renderType.getAsInt()) && missingConditionalValue(effective.get("texture")))
				return blockFieldDiagnostic(elementId, new BlockFieldContract.Issue("FIELD_REQUIRED",
						BlockFieldContract.path(values, "texture"), "Select a block texture for the cross or crop plant model."));
			if (!jsonTruthy(effective.get("isCustomSoundType")) && missingConditionalValue(effective.get("soundOnStep")))
				return blockFieldDiagnostic(elementId, new BlockFieldContract.Issue("FIELD_REQUIRED",
						BlockFieldContract.path(values, "soundOnStep"), "Select a step sound or provide the custom sound fields."));
		}
		return null;
	}

	private Diagnostic blockFieldDiagnostic(UUID elementId, BlockFieldContract.Issue issue) {
		JsonObject args = new JsonObject(); args.addProperty("reason", issue.message()); args.addProperty("field", issue.path());
		return diagnostic(issue.code(), "diagnostic.field_contract_invalid", "{field}: {reason}", args,
				(elementId == null ? "/initialValues" : elementPath(elementId)) + issue.path(), elementId);
	}

	private CommandOutcome denied(Command command, PermissionProfile current, PermissionProfile required) {
		JsonObject denial = new JsonObject();
		denial.addProperty("currentProfile", wire(current));
		denial.addProperty("requiredProfile", wire(required));
		denial.addProperty("approvalRequired", true);
		denial.addProperty("protectedOperation", false);
		Diagnostic diagnostic = diagnostic("PERMISSION_DENIED", "diagnostic.permission_denied",
				"Current permission does not allow this operation.", null, null);
		return new CommandOutcome(result(command, "rejected", currentRevision(command.workspaceId()), JsonNull.INSTANCE,
				JsonNull.INSTANCE, List.of(diagnostic), JsonNull.INSTANCE, denial), List.of());
	}

	private CommandOutcome failed(Command command, long revision, Diagnostic diagnostic) {
		return failed(command, revision, List.of(diagnostic));
	}

	private CommandOutcome failed(Command command, long revision, List<Diagnostic> diagnostics) {
		return new CommandOutcome(result(command, "rejected", revision, JsonNull.INSTANCE, JsonNull.INSTANCE,
				diagnostics, JsonNull.INSTANCE, JsonNull.INSTANCE), List.of());
	}

	private CommandResult result(Command command, String status, long revision, JsonElement task, JsonElement data,
			List<Diagnostic> diagnostics, JsonElement conflict, JsonElement denial) {
		return result(command, status, revision, null, task, data, diagnostics, conflict, denial);
	}

	private CommandResult result(Command command, String status, long revision, RecoveryPoint recoveryPoint,
			JsonElement task, JsonElement data, List<Diagnostic> diagnostics, JsonElement conflict, JsonElement denial) {
		return new CommandResult("command_result", UiCore.SCHEMA_VERSION, command.requestId(), command.workspaceId(),
				command.operation(), status, revision, recoveryPoint == null ? null : recoveryPoint.id(), task, data,
				diagnostics, conflict, denial);
	}

	private Event event(Command command, long revision, long sequence, String eventName, JsonObject payload) {
		return new Event("event", UiCore.SCHEMA_VERSION, ids.get(), command.workspaceId(), revision, sequence,
				clock.instant().toString(), eventName, command.requestId(), payload);
	}

	private WorkspaceSourceService sources(UUID workspaceId, RequestContext context) {
		return new WorkspaceSourceService(workspaceRoot(workspaceId), mutations.workspaceSourceOwnership(),
				history != null && context.permission() != PermissionProfile.READ_ONLY);
	}

	private QueryResult workspaceSources(Query query, WorkspaceState state, RequestContext context) {
		try {
			TransactionResult<JsonObject> read = store.coordinate(query.workspaceId(), state.revision(), current -> {
				try {
					WorkspaceSourceService sources = sources(query.workspaceId(), context);
					return switch (query.operation()) {
						case READ_WORKSPACE_FILE -> sources.read(requiredString(query.payload(), "relativePath"));
						case GET_WORKSPACE_SOURCE_INDEX -> sources.index();
						default -> sources.list(Objects.requireNonNullElse(optionalString(query.payload(), "search"), ""),
								query.payload().has("offset") ? query.payload().get("offset").getAsInt() : 0,
								query.payload().has("limit") ? query.payload().get("limit").getAsInt() : 100);
					};
				} catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
			});
			if (read.status() == TransactionResult.Status.NOT_FOUND) return queryFailure(query, 0, workspaceNotFound());
			if (read.status() == TransactionResult.Status.CONFLICT) return queryFailure(query, read.revision(),
					sourceDiagnostic("WORKSPACE_REVISION_CONFLICT", "The workspace changed while reading source files. Reload the view."));
			return querySuccess(query, read.revision(), read.value());
		} catch (WorkspaceSourceService.SourceFailure exception) {
			return queryFailure(query, state.revision(), sourceDiagnostic(exception.code, exception.getMessage()));
		} catch (java.io.UncheckedIOException exception) {
			return queryFailure(query, state.revision(), sourceDiagnostic("WORKSPACE_SOURCE_IO", exception.getCause().getMessage()));
		}
	}

	private CommandOutcome updateWorkspaceFile(Command command, RequestContext context) {
		if (history == null) return failed(command, currentRevision(command.workspaceId()), historyUnavailable());
		try {
			WorkspaceSourceService sources = sources(command.workspaceId(), context);
			String path = requiredString(command.payload(), "relativePath");
			// Empty text is a valid replacement, but JSON null/numbers are not text.
			JsonElement content = command.payload().get("content");
			if (content == null || !content.isJsonPrimitive() || !content.getAsJsonPrimitive().isString())
				throw new IllegalArgumentException("content must be a string");
			// createNew adds a hand-written file; replacing an existing one still requires the hash from a current read.
			JsonElement createFlag = command.payload().get("createNew");
			if (createFlag != null && (!createFlag.isJsonPrimitive() || !createFlag.getAsJsonPrimitive().isBoolean()))
				throw new IllegalArgumentException("createNew must be a boolean");
			boolean createNew = createFlag != null && createFlag.getAsBoolean();
			if (createNew == command.payload().has("expectedSha256"))
				throw WorkspaceSourceService.failure("WORKSPACE_SOURCE_REQUEST_INVALID",
						"Pass expectedSha256 from a current read to replace a file, or createNew=true to add a new file.");
			WorkspaceSourceService.Edit edit = createNew ? sources.prepareCreate(path, content.getAsString())
					: sources.prepare(path, content.getAsString(), requiredString(command.payload(), "expectedSha256"));
			if (!edit.changed()) {
				TransactionResult<JsonObject> unchanged = store.coordinate(command.workspaceId(), command.expectedRevision(), state -> {
					try { sources.verify(edit); } catch (java.io.IOException exception) { throw new java.io.UncheckedIOException(exception); }
					return edit.result();
				});
				CommandOutcome failure = checkFailure(command, unchanged);
				if (failure != null) return failure;
				return new CommandOutcome(result(command, "completed", unchanged.revision(), JsonNull.INSTANCE,
						edit.result(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of());
			}
			AtomicReference<RecoveryPoint> recovery = new AtomicReference<>();
			TransactionResult<RevisionedWorkspaceStore.Replacement> transaction = store.restore(command.workspaceId(), command.expectedRevision(), newRevision -> {
				WorkspaceState previous = store.read(command.workspaceId()).orElseThrow();
				sources.verify(edit);
				recovery.set(history.createRecoveryPoint(new RecoveryPointRequest((edit.creates() ? "Before source creation: " : "Before source edit: ") + path,
						context.actor(), Objects.requireNonNullElse(optionalString(command.payload(), "clientMutationId"), command.requestId().toString()), RecoveryPointSource.MANUAL)));
				AtomicReference<WorkspaceState> reloaded = new AtomicReference<>();
				try { sources.apply(edit, () -> {
					try {
						WorkspaceState next = reloader == null ? previous.copy() : reloader.reload(command.workspaceId());
						mutations.persistRestoredRevision(next, newRevision);
						reloaded.set(next);
					} catch (Exception exception) {
						try { mutations.persistRestoredRevision(previous, previous.revision()); }
						catch (Exception rollback) { exception.addSuppressed(rollback); }
						throw exception;
					}
				}); } catch (Exception exception) {
					// Source rollback has completed; refresh the adapter's mutable workspace from those restored bytes.
					if (reloader != null) try { reloader.reload(command.workspaceId()); }
					catch (Exception rollback) { exception.addSuppressed(rollback); }
					throw exception;
				}
				return new RevisionedWorkspaceStore.Restoration(reloaded.get(), Set.of("/" + path));
			});
			CommandOutcome failure = checkFailure(command, transaction);
			if (failure != null) return failure;
			JsonObject payload = new JsonObject(); payload.add("changedPaths", GSON.toJsonTree(List.of("/" + path)));
			payload.addProperty("actor", wire(context.actor()));
			return new CommandOutcome(result(command, "committed", transaction.revision(), recovery.get(), JsonNull.INSTANCE,
					edit.result(), List.of(), JsonNull.INSTANCE, JsonNull.INSTANCE), List.of(event(command, transaction.revision(),
					transaction.value().sequence(), "workspace_revision_advanced", payload)));
		} catch (WorkspaceSourceService.SourceFailure exception) {
			return failed(command, currentRevision(command.workspaceId()), sourceDiagnostic(exception.code, exception.getMessage()));
		} catch (IllegalArgumentException exception) {
			return failed(command, currentRevision(command.workspaceId()), invalidPayload(exception.getMessage()));
		} catch (Exception exception) {
			LOG.warn("Workspace source edit failed", exception);
			String detail = exception.getSuppressed().length == 0 ? "The source edit failed and was not committed."
					: "The source edit failed and rollback could not finish. Reload the workspace and inspect the file and recovery point.";
			return failed(command, currentRevision(command.workspaceId()), sourceDiagnostic("WORKSPACE_SOURCE_IO", detail));
		}
	}

	private Diagnostic sourceDiagnostic(String code, String detail) {
		JsonObject args = new JsonObject(); args.addProperty("detail", detail);
		return diagnostic(code, "diagnostic.workspace_source_failed", detail, args, null, null);
	}

	private QueryResult querySuccess(Query query, long revision, JsonElement data) {
		return new QueryResult("query_result", query.schemaVersion(), query.requestId(), query.workspaceId(),
				query.operation(), "succeeded", revision, data, List.of());
	}

	private QueryResult queryFailure(Query query, long revision, Diagnostic diagnostic) {
		return new QueryResult("query_result", query.schemaVersion(), query.requestId(), query.workspaceId(),
				query.operation(), "rejected", revision, JsonNull.INSTANCE, List.of(diagnostic));
	}

	private Diagnostic workspaceNotFound() {
		return diagnostic("WORKSPACE_NOT_FOUND", "diagnostic.workspace_not_found",
				"The requested workspace is not open.", null, null);
	}

	private Diagnostic elementNotFound(UUID elementId) {
		return diagnostic("MOD_ELEMENT_NOT_FOUND", "diagnostic.mod_element_not_found",
				"The requested mod element does not exist.", elementPath(elementId), elementId);
	}

	private Diagnostic invalidPayload(String detail) {
		return diagnostic("COMMAND_PAYLOAD_INVALID", "diagnostic.command_payload_invalid",
				"The command payload is invalid.", null, null);
	}

	private Diagnostic diagnostic(String code, String key, String fallback, String path, UUID elementId) {
		return new Diagnostic(code, UiCore.Severity.ERROR, LocalizedText.of(key, fallback), path, elementId, true,
				fieldLocationActions(path, elementId));
	}

	private Diagnostic diagnostic(String code, String key, String fallback, JsonObject args, String path,
			UUID elementId) {
		return new Diagnostic(code, UiCore.Severity.ERROR, LocalizedText.of(key, fallback, args), path, elementId, true,
				fieldLocationActions(path, elementId));
	}

	private List<ActionHint> fieldLocationActions(String path, UUID elementId) {
		if (path == null || elementId == null)
			return List.of();
		String elementPath = elementPath(elementId);
		if (!path.startsWith(elementPath + "/"))
			return List.of();
		String fieldPath = path.substring(elementPath.length());
		return List.of(new ActionHint("open_field", LocalizedText.of("action.open_field", "Locate invalid field"),
				"open_field", fieldPath));
	}

	private Diagnostic failureDiagnostic(Command command, String code, String key, String fallback, String path,
			UUID elementId, Throwable cause) {
		return failureDiagnostic(command.requestId(), command.workspaceId(), code, key, fallback, path, elementId,
				cause);
	}

	private Diagnostic failureDiagnostic(Query query, String code, String key, String fallback, String path,
			UUID elementId, Throwable cause) {
		return failureDiagnostic(query.requestId(), query.workspaceId(), code, key, fallback, path, elementId, cause);
	}

	private Diagnostic failureDiagnostic(UUID requestId, UUID workspaceId, String code, String key, String fallback,
			String path, UUID elementId, Throwable cause) {
		String failureId = UUID.randomUUID().toString();
		LOG.error(OPERATION_FAILURE, "Copperbench failure {} (code={}, requestId={}, workspaceId={})", failureId, code, requestId,
				workspaceId, cause);
		JsonObject args = new JsonObject();
		args.addProperty("failureId", failureId);
		ActionHint openLogs = new ActionHint("open_logs", LocalizedText.of("action.open_logs", "View logs"),
				"open_logs", failureId);
		return new Diagnostic(code, UiCore.Severity.ERROR, LocalizedText.of(key, fallback, args), path, elementId,
				true, List.of(openLogs));
	}

	private String requiredRegistry(JsonObject payload) {
		String registry = requiredString(payload, "registry");
		if (!REGISTRY_NAMES.contains(registry)) throw new IllegalArgumentException("Unsupported registry: " + registry);
		return registry;
	}

	private RegistryLocation findRegistryEntry(JsonObject registries, UUID entryId) {
		for (String registry : REGISTRY_NAMES) {
			JsonArray entries = registries.getAsJsonArray(registry);
			for (int index = 0; index < entries.size(); index++) {
				JsonObject entry = entries.get(index).getAsJsonObject();
				if (entry.has("id") && entryId.toString().equals(entry.get("id").getAsString()))
					return new RegistryLocation(registry, entries, index, entry);
			}
		}
		return null;
	}

	private Diagnostic validateRegistryName(String registry, JsonObject entry, String name, JsonObject registries,
			UUID ignoredId) {
		boolean valid = switch (registry) {
			case "variables" -> VARIABLE_NAME.matcher(name).matches();
			case "tags" -> RESOURCE_PATH.matcher(name).matches()
					&& RESOURCE_PATH.matcher(entry.has("namespace") ? entry.get("namespace").getAsString() : "mod").matches();
			case "languageKeys" -> LANGUAGE_KEY.matcher(name).matches();
			case "sounds" -> SOUND_NAME.matcher(name).matches();
			default -> false;
		};
		if (!valid) return diagnostic("REGISTRY_ENTRY_NAME_INVALID", "diagnostic.registry_entry_name_invalid",
				"The registry entry name is invalid.", "/newName", null);
		for (JsonElement raw : registries.getAsJsonArray(registry)) {
			JsonObject candidate = raw.getAsJsonObject();
			if (ignoredId != null && candidate.has("id") && ignoredId.toString().equals(candidate.get("id").getAsString()))
				continue;
			if (!registryName(registry, candidate).equals(name)) continue;
			if (!registry.equals("tags") || (string(candidate, "namespace", "mod")
					.equals(string(entry, "namespace", "mod")) && string(candidate, "category", "items")
					.equals(string(entry, "category", "items"))))
				return diagnostic("REGISTRY_ENTRY_NAME_CONFLICT", "diagnostic.registry_entry_name_conflict",
						"A registry entry with this name already exists.", "/newName", null);
		}
		return null;
	}

	/** A sound event plays at least one sound file and belongs to one of the game's sound sources. */
	private Diagnostic validateSoundEntry(JsonObject entry) {
		JsonElement files = entry.get("files");
		boolean filesValid = files != null && files.isJsonArray() && !files.getAsJsonArray().isEmpty();
		if (filesValid) for (JsonElement file : files.getAsJsonArray())
			filesValid &= file.isJsonPrimitive() && file.getAsJsonPrimitive().isString() && SOUND_FILE.matcher(file.getAsString()).matches();
		if (!filesValid) return diagnostic("REGISTRY_SOUND_FILES_INVALID", "diagnostic.registry_sound_files_invalid",
				"A sound event needs at least one sound file, named relative to sounds/ without .ogg (for example lamp/click).",
				"/entry/files", null);
		if (!(entry.get("category") instanceof com.google.gson.JsonPrimitive category) || !SOUND_CATEGORIES.contains(category.getAsString()))
			return diagnostic("REGISTRY_SOUND_CATEGORY_INVALID", "diagnostic.registry_sound_category_invalid",
					"Choose a sound category: " + String.join(", ", new java.util.TreeSet<>(SOUND_CATEGORIES)) + ".", "/entry/category", null);
		if (entry.has("subtitle") && !(entry.get("subtitle").isJsonNull()
				|| entry.get("subtitle").isJsonPrimitive() && entry.get("subtitle").getAsJsonPrimitive().isString()))
			return diagnostic("REGISTRY_SOUND_SUBTITLE_INVALID", "diagnostic.registry_sound_subtitle_invalid",
					"The subtitle must be text.", "/entry/subtitle", null);
		return null;
	}

	private Diagnostic registryEntryNotFound(UUID entryId) {
		return diagnostic("REGISTRY_ENTRY_NOT_FOUND", "diagnostic.registry_entry_not_found",
				"The requested registry entry does not exist.", "/registries/" + entryId, null);
	}

	private static String registryName(String registry, JsonObject entry) {
		return requiredString(entry, registry.equals("languageKeys") ? "key" : "name");
	}

	private static String registryKind(String registry) {
		return switch (registry) {
			case "variables" -> "variable";
			case "tags" -> "tag";
			case "languageKeys" -> "language_key";
			case "sounds" -> "sound";
			default -> throw new IllegalArgumentException("Unsupported registry: " + registry);
		};
	}

	private static JsonObject registrySupport(String state, String reasonCode) {
		JsonObject support = new JsonObject();
		support.addProperty("state", state);
		support.addProperty("reasonCode", reasonCode);
		return support;
	}

	private static JsonObject languageStats(JsonArray entries) {
		Set<String> languages = new HashSet<>();
		Set<String> keys = new HashSet<>();
		int duplicates = 0;
		for (JsonElement raw : entries) {
			JsonObject entry = raw.getAsJsonObject();
			if (!keys.add(string(entry, "key", ""))) duplicates++;
			if (entry.has("translations") && entry.get("translations").isJsonObject())
				languages.addAll(entry.getAsJsonObject("translations").keySet());
		}
		int missing = 0;
		for (JsonElement raw : entries) {
			JsonObject translations = raw.getAsJsonObject().has("translations")
					&& raw.getAsJsonObject().get("translations").isJsonObject()
					? raw.getAsJsonObject().getAsJsonObject("translations") : new JsonObject();
			for (String language : languages)
				if (!translations.has(language) || translations.get(language).getAsString().isBlank()) missing++;
		}
		JsonObject stats = new JsonObject();
		stats.addProperty("keyCount", entries.size());
		stats.addProperty("languageCount", languages.size());
		stats.addProperty("missingTranslationCount", missing);
		stats.addProperty("duplicateKeyCount", duplicates);
		return stats;
	}

	private static int distinctReferenceSources(JsonObject projection) {
		Set<String> sources = new HashSet<>();
		projection.getAsJsonArray("edges").forEach(raw -> sources.add(raw.getAsJsonObject().get("sourceId").getAsString()));
		return sources.size();
	}

	private boolean rewriteRegistryReferences(JsonElement value, String registry, String entryId, String oldName,
			String newName, String path) {
		boolean changed = false;
		if (value == null || value.isJsonNull()) return false;
		if (value.isJsonObject()) {
			JsonObject object = value.getAsJsonObject();
			for (String key : List.copyOf(object.keySet())) {
				JsonElement child = object.get(key);
				String childPath = path + "/" + key;
				if (child.isJsonPrimitive() && child.getAsJsonPrimitive().isString()
						&& child.getAsString().equals(oldName) && registryReferenceField(registry, key, path)) {
					object.addProperty(key, newName);
					changed = true;
				} else changed |= rewriteRegistryReferences(child, registry, entryId, oldName, newName, childPath);
			}
		} else if (value.isJsonArray()) {
			JsonArray array = value.getAsJsonArray();
			for (int index = 0; index < array.size(); index++)
				changed |= rewriteRegistryReferences(array.get(index), registry, entryId, oldName, newName,
						path + "/" + index);
		}
		return changed;
	}

	private static boolean registryReferenceField(String registry, String key, String parentPath) {
		String normalized = key.toLowerCase(Locale.ROOT);
		return switch (registry) {
			case "variables" -> normalized.contains("variable") || normalized.equals("var")
					|| normalized.equals("name") && parentPath.contains("/procedureIr/dependencies");
			case "tags" -> normalized.contains("tag");
			case "languageKeys" -> normalized.contains("language") || normalized.contains("translation");
			case "sounds" -> normalized.contains("sound");
			default -> false;
		};
	}

	private static String string(JsonObject object, String key, String fallback) {
		return object != null && object.has(key) && object.get(key).isJsonPrimitive()
				? object.get(key).getAsString() : fallback;
	}

	private long currentRevision(UUID workspaceId) {
		return store.read(workspaceId).map(WorkspaceState::revision).orElse(0L);
	}

	private static String requiredString(JsonObject object, String property) {
		if (object == null || !object.has(property) || !object.get(property).isJsonPrimitive())
			throw new IllegalArgumentException("Missing string property " + property);
		return object.get(property).getAsString();
	}

	private static String optionalString(JsonObject object, String property) {
		if (object == null || !object.has(property) || !object.get(property).isJsonPrimitive())
			return null;
		return object.get(property).getAsString();
	}

	private static int requiredInt(JsonObject object, String property) {
		if (object == null || !object.has(property) || !object.get(property).isJsonPrimitive())
			throw new IllegalArgumentException("Missing integer property " + property);
		return object.get(property).getAsInt();
	}

	private static Set<String> stringSet(JsonArray values) {
		if (values == null)
			throw new IllegalArgumentException("Missing array property");
		Set<String> result = new HashSet<>();
		values.forEach(value -> result.add(value.getAsString()));
		return result;
	}

	private static String displayName(String value) {
		String[] words = value.split("_");
		List<String> displayWords = new ArrayList<>();
		for (String word : words)
			displayWords.add(word.isEmpty() ? word : Character.toUpperCase(word.charAt(0)) + word.substring(1));
		return String.join(" ", displayWords);
	}

	private static String elementPath(UUID elementId) {
		return "/elements/" + elementId;
	}

	private static JsonObject localized(String key, String fallback) {
		return localized(key, fallback, new JsonObject());
	}

	private static long requiredLong(JsonObject object, String property) {
		if (object == null || !object.has(property) || !object.get(property).isJsonPrimitive())
			throw new IllegalArgumentException("Missing integer property " + property);
		long value = object.get(property).getAsLong();
		if (value < 0) throw new IllegalArgumentException(property + " must not be negative");
		return value;
	}

	private static JsonObject localized(String key, String fallback, JsonObject args) {
		JsonObject value = new JsonObject();
		value.addProperty("key", key);
		value.addProperty("fallback", fallback);
		value.add("args", args == null ? new JsonObject() : args.deepCopy());
		return value;
	}

	private static JsonObject counts() {
		JsonObject counts = new JsonObject();
		counts.addProperty("error", 0);
		counts.addProperty("warning", 0);
		counts.addProperty("info", 0);
		return counts;
	}

	private static JsonArray toArray(List<JsonObject> values) {
		JsonArray array = new JsonArray();
		values.forEach(value -> array.add(value.deepCopy()));
		return array;
	}

	private static String wire(UiCore.Actor actor) {
		return switch (actor) {
			case UI -> "ui";
			case MCP -> "mcp";
			case HEADLESS -> "headless";
			case LEGACY_UI -> "legacy_ui";
			case SYSTEM -> "system";
		};
	}

	private static String wire(PermissionProfile profile) {
		return switch (profile) {
			case READ_ONLY -> "read_only";
			case WORKSPACE -> "workspace";
			case FULL_ACCESS -> "full_access";
		};
	}

	private record Mutation(Element element, long sequence, Diagnostic diagnostic, List<Diagnostic> notes) {
		private static Mutation success(Element element, long sequence) {
			return success(element, sequence, List.of());
		}

		private static Mutation success(Element element, long sequence, List<Diagnostic> notes) {
			return new Mutation(element, sequence, null, List.copyOf(notes));
		}

		private static Mutation rejected(Diagnostic diagnostic) {
			return new Mutation(null, 0, diagnostic, List.of());
		}
	}

	private record TaskMutation(JsonObject task, long sequence) {
	}

	private record RegistryLocation(String registry, JsonArray entries, int index, JsonObject entry) {
	}

	private record RegistryEdit(JsonObject entry, JsonObject data, List<String> changedPaths) {
	}

	private record RefactorDraft(JsonArray operations, Diagnostic diagnostic) {
		private static RefactorDraft success(JsonArray operations) {
			return new RefactorDraft(operations.deepCopy(), null);
		}

		private static RefactorDraft failed(Diagnostic diagnostic) {
			return new RefactorDraft(null, diagnostic);
		}
	}

	private record RegistryMutation(JsonObject entry, long sequence, JsonObject data, Diagnostic diagnostic) {
		private static RegistryMutation success(JsonObject entry, long sequence, JsonObject data) {
			return new RegistryMutation(entry.deepCopy(), sequence, data.deepCopy(), null);
		}

		private static RegistryMutation rejected(Diagnostic diagnostic) {
			return new RegistryMutation(null, 0, null, diagnostic);
		}
	}

	private record DatagenMutation(JsonObject data, long sequence, Diagnostic diagnostic) {
		private static DatagenMutation success(JsonObject data, long sequence) {
			return new DatagenMutation(data.deepCopy(), sequence, null);
		}

		private static DatagenMutation rejected(Diagnostic diagnostic) {
			return new DatagenMutation(null, 0, diagnostic);
		}
	}

	public record AssetImportSelectionGrant(String id, String fileName, long size, String expiresAt) {
		public AssetImportSelectionGrant {
			Objects.requireNonNull(id, "id");
			Objects.requireNonNull(fileName, "fileName");
			Objects.requireNonNull(expiresAt, "expiresAt");
			if (size < 0) throw new IllegalArgumentException("size must not be negative");
		}
	}

	private record AssetImportSourceGrant(String id, Path source, Instant expiresAt) {
	}

	private record AssetImportPlanGrant(String id, UUID workspaceId, String sourceGrantId, AssetImportPlan plan,
			Instant expiresAt) {
	}

	private record AssetImportBatchPlanGrant(String id, UUID workspaceId, List<String> sourceGrantIds,
			AssetImportBatchPlan plan, Instant expiresAt) {
		private AssetImportBatchPlanGrant {
			sourceGrantIds = List.copyOf(sourceGrantIds);
		}
	}

	private record AssetImportMutation(AssetImportService.ApplyResult applied, long sequence, Diagnostic diagnostic) {
		private static AssetImportMutation success(AssetImportService.ApplyResult applied, long sequence) {
			return new AssetImportMutation(applied, sequence, null);
		}

		private static AssetImportMutation rejected(Diagnostic diagnostic) {
			return new AssetImportMutation(null, 0, diagnostic);
		}
	}

	private record BlockbenchPreparation(RecoveryPoint recoveryPoint, long revision, long sequence) {
	}

	private static final class RegistryValidationException extends RuntimeException {
		private final Diagnostic diagnostic;

		private RegistryValidationException(Diagnostic diagnostic) {
			super(diagnostic.code());
			this.diagnostic = diagnostic;
		}

		private Diagnostic diagnostic() { return diagnostic; }
	}

	private record WorkspaceCreationMutation(WorkspaceCreationService.CreationResult creation, long sequence) {
	}

	private static final class ListCursorException extends IllegalArgumentException {
		private final String code;

		private ListCursorException(String code, String message) {
			super(message);
			this.code = code;
		}

		private static ListCursorException invalid(String message) {
			return new ListCursorException("LIST_CURSOR_INVALID", message);
		}

		private static ListCursorException stale(String message) {
			return new ListCursorException("LIST_CURSOR_STALE", message);
		}

		private String code() {
			return code;
		}
	}
}
