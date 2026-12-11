package dev.copperbench.core;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.application.HeadlessWorkspaceEntryAdapter;
import dev.copperbench.core.application.LegacyWorkspaceEntryAdapter;
import dev.copperbench.core.application.McpWorkspaceEntryAdapter;
import dev.copperbench.core.application.WorkspaceApplicationService;
import dev.copperbench.core.application.WorkspaceTaskGateway;
import dev.copperbench.core.application.WorkspaceMutationGateway;
import dev.copperbench.core.contract.UiCore;
import dev.copperbench.core.contract.UiCore.Actor;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.CommandOutcome;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.contract.UiCore.PermissionProfile;
import dev.copperbench.core.contract.UiCore.Query;
import dev.copperbench.core.contract.UiCore.RequestContext;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.core.workspace.WorkspaceState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceApplicationServiceTest {

	private static final UUID WORKSPACE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-16T06:50:00Z"), ZoneOffset.UTC);
	private static final Gson GSON = UiCore.wireGson();

	@Test void twoEntryAdaptersUseTheSameQueryRules() {
		Fixture fixture = fixture();
		Query query = Query.of(uuid(90), WORKSPACE_ID, Operation.GET_WORKBENCH, new JsonObject());
		LegacyWorkspaceEntryAdapter legacy = new LegacyWorkspaceEntryAdapter(fixture.service);
		HeadlessWorkspaceEntryAdapter headless = new HeadlessWorkspaceEntryAdapter(fixture.service,
				PermissionProfile.WORKSPACE);

		assertEquals(GSON.toJsonTree(legacy.query(query)), GSON.toJsonTree(headless.query(query)));
	}

	@Test void doctorIsReadOnlyAndDoesNotAcceptProbeOrApprovalPayloads() {
		Fixture fixture = fixture();
		HeadlessWorkspaceEntryAdapter entry = new HeadlessWorkspaceEntryAdapter(fixture.service, PermissionProfile.READ_ONLY);
		var before = entry.query(Query.of(uuid(90), WORKSPACE_ID, Operation.GET_WORKBENCH, new JsonObject()));
		var result = entry.query(Query.of(uuid(91), WORKSPACE_ID, Operation.GET_WORKSPACE_DOCTOR, new JsonObject()));
		assertEquals("succeeded", result.status());
		assertEquals(before.revision(), result.revision());
		assertTrue(result.data().getAsJsonObject().get("readOnly").getAsBoolean());
		JsonObject forbidden = new JsonObject(); forbidden.addProperty("probeNetwork", true);
		var rejected = entry.query(Query.of(uuid(92), WORKSPACE_ID, Operation.GET_WORKSPACE_DOCTOR, forbidden));
		assertNotEquals("succeeded", rejected.status());
		assertEquals(before.revision(), rejected.revision());
	}

	@Test void blockCreationAndExistingEditorsKeepTheEnvironmentContract() {
		Fixture fixture = fixture();
		HeadlessWorkspaceEntryAdapter reader = new HeadlessWorkspaceEntryAdapter(fixture.service, PermissionProfile.READ_ONLY);
		var environment = reader.query(Query.of(uuid(90), WORKSPACE_ID, Operation.GET_WORKSPACE_ENVIRONMENT, new JsonObject()));
		assertEquals("succeeded", environment.status());
		JsonObject contract = environment.data().getAsJsonObject().getAsJsonObject("fieldContracts").getAsJsonObject("block");
		JsonObject previewPayload = new JsonObject(); previewPayload.addProperty("elementType", "block");
		var preview = reader.query(Query.of(uuid(91), WORKSPACE_ID, Operation.GET_MOD_ELEMENT_EDITOR, previewPayload));
		assertEquals("succeeded", preview.status());
		assertEquals(0, preview.revision());
		assertEquals(contract, preview.data().getAsJsonObject().get("fieldContract"));

		var created = fixture.service.execute(createTypedCommand(uuid(30), 0, "block", "contract_probe", new JsonObject()),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE)).result();
		assertEquals("committed", created.status());
		JsonObject editorPayload = new JsonObject();
		editorPayload.add("elementId", created.data().getAsJsonObject().getAsJsonObject("element").get("id"));
		var editor = reader.query(Query.of(uuid(92), WORKSPACE_ID, Operation.GET_MOD_ELEMENT_EDITOR, editorPayload));
		assertEquals("succeeded", editor.status());
		assertEquals(created.newRevision(), editor.revision());
		assertEquals(contract, editor.data().getAsJsonObject().get("fieldContract"));
	}

	@Test void environmentSummaryKeepsContractNamesWithoutTheirFieldsAndFullStaysTheDefault() {
		Fixture fixture = fixture();
		HeadlessWorkspaceEntryAdapter reader = new HeadlessWorkspaceEntryAdapter(fixture.service, PermissionProfile.READ_ONLY);
		var full = reader.query(Query.of(uuid(93), WORKSPACE_ID, Operation.GET_WORKSPACE_ENVIRONMENT, new JsonObject()));
		JsonObject summaryPayload = new JsonObject(); summaryPayload.addProperty("fieldContracts", "summary");
		var summary = reader.query(Query.of(uuid(94), WORKSPACE_ID, Operation.GET_WORKSPACE_ENVIRONMENT, summaryPayload));
		assertEquals("succeeded", summary.status());
		JsonObject fullData = full.data().getAsJsonObject(), summaryData = summary.data().getAsJsonObject();
		assertEquals("full", fullData.get("fieldContractDetail").getAsString());
		assertEquals("summary", summaryData.get("fieldContractDetail").getAsString());
		JsonObject fullContracts = fullData.getAsJsonObject("fieldContracts"), summaryContracts = summaryData.getAsJsonObject("fieldContracts");
		assertEquals(fullContracts.keySet(), summaryContracts.keySet());
		JsonObject block = summaryContracts.getAsJsonObject("block");
		assertEquals(fullContracts.getAsJsonObject("block").get("supported"), block.get("supported"));
		assertEquals(fullContracts.getAsJsonObject("block").getAsJsonArray("fields").size(), block.get("fieldCount").getAsInt());
		assertFalse(block.has("fields"));
		assertTrue(summaryData.toString().length() < fullData.toString().length());
		for (var contract : summaryContracts.entrySet())
			assertFalse(contract.getValue().getAsJsonObject().has("fields"), contract.getKey() + " must not carry its fields");
		for (String key : List.of("generator", "execution", "versionTracks", "workspaceRoot", "agentWorkflow"))
			assertEquals(fullData.get(key), summaryData.get(key), key);

		JsonObject invalid = new JsonObject(); invalid.addProperty("fieldContracts", "brief");
		assertNotEquals("succeeded", reader.query(Query.of(uuid(95), WORKSPACE_ID, Operation.GET_WORKSPACE_ENVIRONMENT, invalid)).status());
	}

	@Test void stage12BiomeAndDimensionExposeCanonicalElementReferencePickers() {
		Fixture fixture = fixture();
		assertEquals("committed", fixture.service.execute(
				createTypedCommand(uuid(30), 0, "block", "copper_stone", new JsonObject()),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE)).result().status());
		CommandOutcome biomeCreated = fixture.service.execute(
				createTypedCommand(uuid(31), 1, "biome", "copper_grove", new JsonObject()),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		assertEquals("committed", biomeCreated.result().status());
		String biomeId = biomeCreated.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString();
		CommandOutcome dimensionCreated = fixture.service.execute(
				createTypedCommand(uuid(32), 2, "dimension", "copper_realm", new JsonObject()),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		assertEquals("committed", dimensionCreated.result().status());
		String dimensionId = dimensionCreated.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString();

		JsonObject biomePayload = new JsonObject();
		biomePayload.addProperty("elementId", biomeId);
		JsonObject biomeEditor = fixture.service.query(Query.of(uuid(33), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, biomePayload),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE)).data().getAsJsonObject();
		JsonObject ground = findEditorField(biomeEditor, "/groundBlock");
		assertNotNull(ground);
		assertEquals("element_reference", ground.get("control").getAsString());
		assertEquals("Blocks.GRASS", ground.get("value").getAsString());
		assertTrue(ground.get("required").getAsBoolean());
		assertTrue(editorFieldHasOption(ground, "CUSTOM:copper_stone"));

		JsonObject dimensionPayload = new JsonObject();
		dimensionPayload.addProperty("elementId", dimensionId);
		JsonObject dimensionEditor = fixture.service.query(Query.of(uuid(34), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, dimensionPayload),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE)).data().getAsJsonObject();
		JsonObject filler = findEditorField(dimensionEditor, "/mainFillerBlock");
		assertNotNull(filler);
		assertEquals("element_reference", filler.get("control").getAsString());
		assertEquals("Blocks.STONE#0", filler.get("value").getAsString());
		assertTrue(editorFieldHasOption(filler, "CUSTOM:copper_stone"));

		JsonObject biomes = findEditorField(dimensionEditor, "/biomesInDimension");
		assertNotNull(biomes);
		assertEquals("element_reference_list", biomes.get("control").getAsString());
		assertTrue(biomes.get("value").isJsonArray());
		assertTrue(biomes.getAsJsonArray("value").isEmpty());
		assertTrue(biomes.get("required").getAsBoolean());
		assertTrue(editorFieldHasOption(biomes, "CUSTOM:copper_grove"));
		assertTrue(editorFieldHasOption(biomes, "#is_overworld"));
	}

	@Test void stage12WorldgenConditionalFieldsMirrorUpstreamNonNullIf() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		CommandOutcome biomeCreated = fixture.service.execute(
				createTypedCommand(uuid(35), 0, "biome", "conditional_grove", new JsonObject()), context);
		assertEquals("committed", biomeCreated.result().status());
		String biomeId = biomeCreated.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString();

		JsonObject biomePayload = new JsonObject();
		biomePayload.addProperty("elementId", biomeId);
		JsonObject biomeEditor = fixture.service.query(Query.of(uuid(36), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, biomePayload), context).data().getAsJsonObject();
		JsonObject spawnParticles = findEditorField(biomeEditor, "/spawnParticles");
		JsonObject particleToSpawn = findEditorField(biomeEditor, "/particleToSpawn");
		assertNotNull(spawnParticles);
		assertFalse(spawnParticles.get("value").getAsBoolean());
		assertNotNull(particleToSpawn);
		assertTrue(particleToSpawn.get("value").isJsonNull());
		assertEquals("any_truthy", particleToSpawn.getAsJsonObject("condition").get("operator").getAsString());
		assertEquals("/spawnParticles",
				particleToSpawn.getAsJsonObject("condition").getAsJsonArray("paths").get(0).getAsString());

		CommandOutcome dimensionCreated = fixture.service.execute(
				createTypedCommand(uuid(37), 1, "dimension", "conditional_realm", new JsonObject()), context);
		assertEquals("committed", dimensionCreated.result().status());
		String dimensionId = dimensionCreated.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString();
		JsonObject dimensionPayload = new JsonObject();
		dimensionPayload.addProperty("elementId", dimensionId);
		JsonObject dimensionEditor = fixture.service.query(Query.of(uuid(38), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, dimensionPayload), context).data().getAsJsonObject();
		JsonObject enablePortal = findEditorField(dimensionEditor, "/enablePortal");
		JsonObject portalFrame = findEditorField(dimensionEditor, "/portalFrame");
		assertNotNull(enablePortal);
		assertFalse(enablePortal.get("value").getAsBoolean());
		assertNotNull(portalFrame);
		assertTrue(portalFrame.get("value").isJsonNull());
		assertEquals("/enablePortal",
				portalFrame.getAsJsonObject("condition").getAsJsonArray("paths").get(0).getAsString());

		JsonObject enablePortalChange = new JsonObject();
		enablePortalChange.addProperty("path", "/enablePortal");
		enablePortalChange.addProperty("value", true);
		JsonArray changes = new JsonArray();
		changes.add(enablePortalChange);
		JsonObject previewPayload = new JsonObject();
		previewPayload.addProperty("elementId", dimensionId);
		previewPayload.add("changes", changes);
		JsonObject preview = fixture.service.query(Query.of(uuid(39), WORKSPACE_ID,
				Operation.PREVIEW_MOD_ELEMENT_CHANGE, previewPayload), context).data().getAsJsonObject();
		assertFalse(preview.get("canApply").getAsBoolean());
		assertEquals("FIELD_REQUIRED_BY_CONDITION",
				preview.getAsJsonArray("diagnostics").get(0).getAsJsonObject().get("code").getAsString());
		JsonObject portalDiagnostic = preview.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
		assertEquals("/elements/" + dimensionId + "/portalFrame", portalDiagnostic.get("path").getAsString());
		assertEquals("open_field", portalDiagnostic.getAsJsonArray("actions").get(0).getAsJsonObject()
				.get("kind").getAsString());
		assertEquals("/portalFrame", portalDiagnostic.getAsJsonArray("actions").get(0)
				.getAsJsonObject().get("target").getAsString());

		Fixture createFixture = fixture();
		JsonObject invalidInitial = new JsonObject();
		invalidInitial.addProperty("enablePortal", true);
		CommandOutcome invalidCreate = createFixture.service.execute(
				createTypedCommand(uuid(40), 0, "dimension", "invalid_portal_realm", invalidInitial), context);
		assertEquals("rejected", invalidCreate.result().status());
		assertEquals("FIELD_REQUIRED_BY_CONDITION", invalidCreate.result().diagnostics().get(0).code());

		Fixture plantCreateFixture = fixture();
		JsonObject invalidDoublePlant = new JsonObject();
		invalidDoublePlant.addProperty("plantType", "double");
		CommandOutcome invalidDoublePlantCreate = plantCreateFixture.service.execute(
				createTypedCommand(uuid(41), 0, "plant", "invalid_double_plant", invalidDoublePlant), context);
		assertEquals("rejected", invalidDoublePlantCreate.result().status());
		assertEquals("FIELD_REQUIRED_BY_CONDITION", invalidDoublePlantCreate.result().diagnostics().get(0).code());
		assertEquals("plantType %= double", invalidDoublePlantCreate.result().diagnostics().get(0).message().args().get("condition").getAsString());
	}

	@Test void stage12LivingEntityEditorProvidesReferenceCandidatesAndSemanticGenerationImpact() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		JsonObject entityValues = new JsonObject();
		entityValues.addProperty("mobName", "copper_guardian");
		entityValues.addProperty("mobLabel", "Copper Guardian");
		entityValues.addProperty("health", 20);
		entityValues.addProperty("mobModelTexture", "textures/entity/copper_guardian.png");
		entityValues.addProperty("whenMobDies", "guardian_cleanup");
		CommandOutcome created = fixture.service.execute(
				createTypedCommand(uuid(31), 0, "livingentity", "copper_guardian", entityValues), context);
		String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString();

		JsonObject procedureValues = new JsonObject();
		procedureValues.addProperty("procedurexml", "<xml xmlns=\"https://developers.google.com/blockly/xml\"></xml>");
		CommandOutcome procedure = fixture.service.execute(
				createTypedCommand(uuid(32), 1, "procedure", "guardian_cleanup", procedureValues), context);
		assertEquals("committed", procedure.result().status());

		JsonObject editorPayload = new JsonObject();
		editorPayload.addProperty("elementId", elementId);
		var editorResult = fixture.service.query(Query.of(uuid(33), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, editorPayload), context);
		JsonObject editor = editorResult.data().getAsJsonObject();
		JsonObject deathProcedure = findEditorField(editor, "/whenMobDies");
		assertNotNull(deathProcedure);
		assertEquals("procedure_reference", deathProcedure.get("control").getAsString());
		assertTrue(deathProcedure.getAsJsonArray("options").asList().stream()
				.anyMatch(option -> option.getAsJsonObject().get("value").getAsString().equals("guardian_cleanup")));

		JsonArray changes = new JsonArray();
		JsonObject health = new JsonObject();
		health.addProperty("path", "/health");
		health.addProperty("value", 32);
		changes.add(health);
		JsonObject texture = new JsonObject();
		texture.addProperty("path", "/mobModelTexture");
		texture.addProperty("value", "textures/entity/copper_guardian_alt.png");
		changes.add(texture);
		JsonObject previewPayload = new JsonObject();
		previewPayload.addProperty("elementId", elementId);
		previewPayload.add("changes", changes);

		var previewResult = fixture.service.query(Query.of(uuid(34), WORKSPACE_ID,
				Operation.PREVIEW_MOD_ELEMENT_CHANGE, previewPayload), context);
		JsonObject preview = previewResult.data().getAsJsonObject();
		assertEquals(2, preview.getAsJsonObject("semanticSummary").get("changedFieldCount").getAsInt());
		JsonArray sections = preview.getAsJsonObject("semanticSummary").getAsJsonArray("sections");
		assertTrue(sections.asList().stream().anyMatch(section -> section.getAsString().equals("attributes")));
		assertTrue(sections.asList().stream().anyMatch(section -> section.getAsString().equals("resources")));
		JsonObject impact = preview.getAsJsonObject("generationImpact");
		assertTrue(impact.get("requiresRegeneration").getAsBoolean());
		assertEquals("fabric-1.21.1", impact.get("generatorId").getAsString());
		assertTrue(impact.getAsJsonArray("affectedDomains").asList().stream()
				.anyMatch(domain -> domain.getAsString().equals("entity_definition")));
		assertTrue(impact.getAsJsonArray("affectedDomains").asList().stream()
				.anyMatch(domain -> domain.getAsString().equals("client_resources")));
	}

	@Test void legacyMcpAndHeadlessEntriesProduceTheSameElementResultAndEvent() {
		Fixture legacyFixture = fixture();
		Fixture mcpFixture = fixture();
		Fixture headlessFixture = fixture();
		Command command = createCommand(uuid(91), "signal_lantern");
		LegacyWorkspaceEntryAdapter legacy = new LegacyWorkspaceEntryAdapter(legacyFixture.service);
		McpWorkspaceEntryAdapter mcp = new McpWorkspaceEntryAdapter(mcpFixture.service,
				PermissionProfile.WORKSPACE);
		HeadlessWorkspaceEntryAdapter headless = new HeadlessWorkspaceEntryAdapter(headlessFixture.service,
				PermissionProfile.WORKSPACE);

		var legacyOutcome = GSON.toJsonTree(legacy.execute(command));
		assertEquals(legacyOutcome, GSON.toJsonTree(mcp.execute(command)));
		assertEquals(legacyOutcome, GSON.toJsonTree(headless.execute(command)));
	}

	@Test void concurrentCommandsBasedOnOneRevisionCommitExactlyOnce() throws Exception {
		Fixture fixture = fixture();
		Command first = createCommand(uuid(1), "signal_lantern");
		Command second = createCommand(uuid(2), "trail_marker");
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			List<Callable<CommandOutcome>> calls = List.of(() -> fixture.service.execute(first, context),
					() -> fixture.service.execute(second, context));
			List<Future<CommandOutcome>> futures = executor.invokeAll(calls);
			List<String> statuses = futures.stream().map(future -> {
				try {
					return future.get().result().status();
				} catch (Exception exception) {
					throw new RuntimeException(exception);
				}
			}).toList();
			assertEquals(1, statuses.stream().filter("committed"::equals).count());
			assertEquals(1, statuses.stream().filter("rejected"::equals).count());
			assertEquals(1, fixture.store.read(WORKSPACE_ID).orElseThrow().revision());
			assertEquals(1, fixture.store.read(WORKSPACE_ID).orElseThrow().elements().size());
		} finally {
			executor.shutdownNow();
		}
	}

	@Test void persistenceFailureRejectsTheCandidateWithoutAdvancingRevision() {
		RevisionedWorkspaceStore store = registeredStore();
		SequentialIds ids = new SequentialIds();
		WorkspaceApplicationService service = new WorkspaceApplicationService(store,
				new InMemoryWorkspaceTaskGateway(CLOCK, ids), (_, _, _, _) -> {
					throw new IllegalStateException("simulated persistence failure");
				}, CLOCK, ids);

		CommandOutcome outcome = service.execute(createCommand(uuid(15), "failed_element"),
				new RequestContext(Actor.HEADLESS, PermissionProfile.WORKSPACE));

		assertEquals("rejected", outcome.result().status());
		var diagnostic = outcome.result().diagnostics().getFirst();
		assertEquals("WORKSPACE_PERSISTENCE_FAILED", diagnostic.code());
		assertDoesNotThrow(() -> UUID.fromString(diagnostic.message().args().get("failureId").getAsString()));
		assertFalse(diagnostic.message().fallback().contains("simulated persistence failure"));
		assertEquals("open_logs", diagnostic.actions().getFirst().kind());
		assertEquals(diagnostic.message().args().get("failureId").getAsString(),
				diagnostic.actions().getFirst().target());
		assertEquals(0, store.read(WORKSPACE_ID).orElseThrow().revision());
		assertTrue(store.read(WORKSPACE_ID).orElseThrow().elements().isEmpty());
		assertTrue(outcome.events().isEmpty());
	}

	@Test void datagenPublicationRollsBackStagedFilesWhenWorkspaceMetadataPersistenceFails() {
		RevisionedWorkspaceStore store = registeredStore();
		SequentialIds ids = new SequentialIds();
		DatagenTaskGateway tasks = new DatagenTaskGateway();
		WorkspaceMutationGateway failingPersistence = new WorkspaceMutationGateway() {
			@Override public void persist(WorkspaceState before, WorkspaceState after, Operation operation,
					WorkspaceState.Element affectedElement) {
			}

			@Override public void persistWorkspaceData(WorkspaceState before, WorkspaceState after,
					Operation operation) {
				throw new IllegalStateException("simulated datagen metadata failure");
			}
		};
		WorkspaceApplicationService service = new WorkspaceApplicationService(store, tasks, failingPersistence,
				CLOCK, ids);
		JsonObject payload = new JsonObject();
		payload.addProperty("clientMutationId", uuid(18).toString());
		payload.addProperty("taskId", DatagenTaskGateway.TASK_ID.toString());
		payload.addProperty("manifestHash", "a".repeat(64));

		CommandOutcome outcome = service.execute(Command.of(uuid(19), WORKSPACE_ID, 0,
				Operation.PUBLISH_DATAGEN_OUTPUT, payload),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));

		assertEquals("rejected", outcome.result().status());
		assertEquals("WORKSPACE_PERSISTENCE_FAILED", outcome.result().diagnostics().getFirst().code());
		assertTrue(tasks.published);
		assertTrue(tasks.rolledBack);
		assertFalse(tasks.completed);
		assertEquals(0, store.read(WORKSPACE_ID).orElseThrow().revision());
	}

	@Test void staleWorkspaceCreationDoesNotWriteToDisk(@TempDir Path temporaryDirectory) {
		Fixture fixture = fixture();
		Path target = temporaryDirectory.resolve("must-not-be-created");
		JsonObject payload = new JsonObject();
		payload.addProperty("clientMutationId", uuid(16).toString());
		payload.addProperty("generatorId", "fabric-1.21.1");
		payload.addProperty("modName", "Stale Workspace");
		payload.addProperty("modId", "stale_workspace");
		payload.addProperty("packageName", "dev.copperbench.stale");
		payload.addProperty("workspaceFolderPath", target.toString());
		payload.addProperty("userApproved", true);

		CommandOutcome outcome = fixture.service.execute(
				Command.of(uuid(17), WORKSPACE_ID, 1, Operation.CREATE_WORKSPACE, payload),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));

		assertEquals("rejected", outcome.result().status());
		assertEquals("WORKSPACE_REVISION_CONFLICT", outcome.result().diagnostics().getFirst().code());
		assertFalse(Files.exists(target));
	}

	@Test void rejectedFieldUpdateLeavesRevisionAndValuesUntouched() {
		Fixture fixture = fixture();
		CommandOutcome created = fixture.service.execute(createCommand(uuid(3), "copper_lamp"),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		UUID elementId = UUID.fromString(created.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString());
		JsonObject payload = new JsonObject();
		payload.addProperty("clientMutationId", uuid(4).toString());
		payload.addProperty("elementId", elementId.toString());
		JsonObject change = new JsonObject();
		change.addProperty("path", "/fields/hardness");
		change.addProperty("value", 64001);
		JsonArray changes = new JsonArray();
		changes.add(change);
		payload.add("changes", changes);

		CommandOutcome outcome = fixture.service.execute(
				Command.of(uuid(5), WORKSPACE_ID, 1, Operation.UPDATE_MOD_ELEMENT, payload),
				new RequestContext(Actor.MCP, PermissionProfile.WORKSPACE));

		assertEquals("rejected", outcome.result().status());
		var diagnostic = outcome.result().diagnostics().getFirst();
		assertEquals("FIELD_VALUE_OUT_OF_RANGE", diagnostic.code());
		assertTrue(diagnostic.message().args().get("reason").getAsString().contains("64000"));
		assertEquals("/elements/" + elementId + "/fields/hardness", diagnostic.path());
		assertEquals(elementId, diagnostic.elementId());
		assertEquals("open_field", diagnostic.actions().getFirst().kind());
		assertEquals("/fields/hardness", diagnostic.actions().getFirst().target());
		WorkspaceState state = fixture.store.read(WORKSPACE_ID).orElseThrow();
		assertEquals(1, state.revision());
		assertTrue(!state.element(elementId).values().has("fields"));
	}

	@Test void taskAcceptanceDoesNotAdvanceContentRevisionAndEventsAreMonotonic() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		CommandOutcome created = fixture.service.execute(createCommand(uuid(6), "signal_lantern"), context);
		JsonObject taskPayload = new JsonObject();
		taskPayload.addProperty("clientMutationId", uuid(7).toString());
		taskPayload.addProperty("scope", "workspace");
		CommandOutcome build = fixture.service.execute(
				Command.of(uuid(8), WORKSPACE_ID, 1, Operation.BUILD_WORKSPACE, taskPayload), context);

		assertEquals("accepted", build.result().status());
		assertEquals(1, build.result().newRevision());
		assertEquals(1, fixture.store.read(WORKSPACE_ID).orElseThrow().revision());
		assertNotEquals(created.events().getFirst().sequence(), build.events().getFirst().sequence());
		assertTrue(created.events().getFirst().sequence() < build.events().getFirst().sequence());
	}

	@Test void readOnlyEditorMarksFieldsAndCapabilitiesUnavailable() {
		Fixture fixture = fixture();
		CommandOutcome created = fixture.service.execute(createCommand(uuid(10), "signal_lantern"),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString();
		JsonObject payload = new JsonObject();
		payload.addProperty("elementId", elementId);

		var result = fixture.service.query(Query.of(uuid(11), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, payload),
				new RequestContext(Actor.HEADLESS, PermissionProfile.READ_ONLY));
		JsonObject editor = result.data().getAsJsonObject();
		JsonArray fields = editor.getAsJsonArray("sections").get(0).getAsJsonObject().getAsJsonArray("fields");

		assertTrue(fields.get(0).getAsJsonObject().get("readOnly").getAsBoolean());
		for (var capability : editor.getAsJsonArray("capabilities"))
			assertEquals("unavailable", capability.getAsJsonObject().get("availability").getAsString());
	}

	@Test void stage12LivingEntityEditorUsesDomainSectionsAndPreservesUnknownFields() {
		Fixture fixture = fixture();
		JsonObject initialValues = new JsonObject();
		initialValues.addProperty("mobModelName", "Biped");
		initialValues.addProperty("mobModelTexture", "zombie.png");
		initialValues.addProperty("health", 40);
		initialValues.addProperty("movementSpeed", 0.35);
		initialValues.addProperty("hasAI", true);
		initialValues.addProperty("equipmentMainHand", "Items.IRON_SWORD");
		initialValues.addProperty("spawnThisMob", true);
		initialValues.addProperty("spawningProbability", 20);
		initialValues.addProperty("onMobTickUpdate", "tick_entity");
		JsonObject future = new JsonObject();
		future.addProperty("enabled", true);
		initialValues.add("futureEntityTuning", future);

		CommandOutcome created = fixture.service.execute(
				createElementCommand(uuid(20), "livingentity", "copper_golem", initialValues),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString();
		JsonObject payload = new JsonObject();
		payload.addProperty("elementId", elementId);

		var result = fixture.service.query(Query.of(uuid(21), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, payload),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		JsonArray sections = result.data().getAsJsonObject().getAsJsonArray("sections");

		assertEquals(9, sections.size());
		assertEquals("identity", sections.get(0).getAsJsonObject().get("id").getAsString());
		assertEquals("appearance", sections.get(1).getAsJsonObject().get("id").getAsString());
		assertEquals("resources", sections.get(2).getAsJsonObject().get("id").getAsString());
		assertEquals("attributes", sections.get(3).getAsJsonObject().get("id").getAsString());
		assertEquals("behavior", sections.get(4).getAsJsonObject().get("id").getAsString());
		assertEquals("equipment", sections.get(5).getAsJsonObject().get("id").getAsString());
		assertEquals("spawning", sections.get(6).getAsJsonObject().get("id").getAsString());
		assertEquals("events", sections.get(7).getAsJsonObject().get("id").getAsString());
		assertEquals("advanced", sections.get(8).getAsJsonObject().get("id").getAsString());

		JsonObject texture = editorField(sections, "/mobModelTexture");
		assertEquals("resource_reference", texture.get("control").getAsString());
		assertTrue(texture.get("required").getAsBoolean());
		JsonObject event = editorField(sections, "/onMobTickUpdate");
		assertEquals("procedure_reference", event.get("control").getAsString());
		JsonObject health = editorField(sections, "/health");
		assertEquals("number", health.get("control").getAsString());
		assertEquals(0, health.getAsJsonObject("constraints").get("min").getAsInt());
		assertEquals(1024, health.getAsJsonObject("constraints").get("max").getAsInt());
		assertEquals("advanced", editorSectionId(sections, "/futureEntityTuning/enabled"));
	}

	@Test void stage12P0TypesUseDepthSectionsWhileLegacyTypesKeepGeneralProjection() {
		for (String type : List.of("biome", "dimension", "gui")) {
			Fixture fixture = fixture();
			JsonObject initialValues = new JsonObject();
			switch (type) {
				case "biome" -> {
					initialValues.addProperty("temperature", 0.5);
					initialValues.addProperty("treeType", 0);
					initialValues.addProperty("villageType", "plains");
				}
				case "dimension" -> {
					initialValues.addProperty("seaLevel", 63);
					initialValues.addProperty("worldGenType", "Normal world gen");
					initialValues.addProperty("skyType", "NORMAL");
				}
				case "gui" -> {
					initialValues.addProperty("type", 0);
					initialValues.addProperty("width", 176);
					initialValues.addProperty("height", 166);
				}
				default -> throw new AssertionError(type);
			}
			CommandOutcome created = fixture.service.execute(
					createElementCommand(uuid(22), type, "depth_sample", initialValues),
					new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
			String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element")
					.get("id").getAsString();
			JsonObject payload = new JsonObject();
			payload.addProperty("elementId", elementId);
			JsonArray sections = queryEditorSections(fixture, payload, uuid(23),
					new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
			assertTrue(sections.size() > 1, type + " should expose Stage 12 depth sections");
			assertEquals("identity", sections.get(0).getAsJsonObject().get("id").getAsString());
			if (type.equals("biome")) {
				JsonObject temperature = editorField(sections, "/temperature");
				assertEquals(-1, temperature.getAsJsonObject("constraints").get("min").getAsInt());
				assertEquals(2, temperature.getAsJsonObject("constraints").get("max").getAsInt());
				JsonObject treeType = editorField(sections, "/treeType");
				assertEquals("select", treeType.get("control").getAsString());
				assertEquals(0, treeType.getAsJsonArray("options").get(0).getAsJsonObject().get("value").getAsInt());
			} else if (type.equals("dimension")) {
				JsonObject seaLevel = editorField(sections, "/seaLevel");
				assertEquals(-1024, seaLevel.getAsJsonObject("constraints").get("min").getAsInt());
				assertEquals(1024, seaLevel.getAsJsonObject("constraints").get("max").getAsInt());
				assertEquals("select", editorField(sections, "/worldGenType").get("control").getAsString());
			} else {
				JsonObject guiType = editorField(sections, "/type");
				assertEquals("select", guiType.get("control").getAsString());
				assertEquals(0, guiType.getAsJsonArray("options").get(0).getAsJsonObject().get("value").getAsInt());
				JsonObject width = editorField(sections, "/width");
				assertEquals(512, width.getAsJsonObject("constraints").get("max").getAsInt());
			}
		}

		Fixture legacyFixture = fixture();
		CommandOutcome block = legacyFixture.service.execute(createCommand(uuid(24), "legacy_block"),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		JsonObject payload = new JsonObject();
		payload.addProperty("elementId", block.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString());
		JsonArray sections = legacyFixture.service.query(Query.of(uuid(25), WORKSPACE_ID,
				Operation.GET_MOD_ELEMENT_EDITOR, payload),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE)).data().getAsJsonObject()
				.getAsJsonArray("sections");
		assertEquals(1, sections.size());
		assertEquals("general", sections.get(0).getAsJsonObject().get("id").getAsString());
	}

	@Test void stage12WaveBAndCUseUpstreamMetadataForTypedControls() {
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);

		Fixture projectileFixture = fixture();
		CommandOutcome projectileCreated = projectileFixture.service.execute(
				createElementCommand(uuid(60), "projectile", "copper_bolt", new JsonObject()), context);
		JsonArray projectileSections = editorSections(projectileFixture, projectileCreated, uuid(61), context);
		assertTrue(projectileSections.size() > 1);
		assertEquals("element_reference", editorField(projectileSections, "/projectileItem").get("control").getAsString());
		assertTrue(editorField(projectileSections, "/projectileItem").getAsJsonArray("referenceTypes").asList()
				.stream().anyMatch(type -> type.getAsString().equals("item")));
		JsonObject power = editorField(projectileSections, "/power");
		assertEquals("number", power.get("control").getAsString());
		assertEquals(0.0, power.getAsJsonObject("constraints").get("min").getAsDouble());
		assertEquals(100.0, power.getAsJsonObject("constraints").get("max").getAsDouble());
		assertEquals(0.1, power.getAsJsonObject("constraints").get("step").getAsDouble());
		assertEquals("resource_reference",
				editorField(projectileSections, "/customModelTexture").get("control").getAsString());
		assertEquals("entity", editorField(projectileSections, "/customModelTexture").get("resourceType").getAsString());
		assertEquals("procedure_reference", editorField(projectileSections, "/onHitsBlock").get("control").getAsString());
		assertEquals("attributes", editorSectionId(projectileSections, "/damage"));
		assertEquals("events", editorSectionId(projectileSections, "/onFlyingTick"));

		Fixture structureFixture = fixture();
		CommandOutcome structureCreated = structureFixture.service.execute(
				createElementCommand(uuid(62), "structure", "copper_ruin", new JsonObject()), context);
		JsonArray structureSections = editorSections(structureFixture, structureCreated, uuid(63), context);
		JsonObject provider = editorField(structureSections, "/startHeightProviderType");
		assertEquals("select", provider.get("control").getAsString());
		assertTrue(provider.getAsJsonArray("options").size() >= 4);
		JsonObject minHeight = editorField(structureSections, "/startHeightMin");
		assertEquals(-64.0, minHeight.getAsJsonObject("constraints").get("min").getAsDouble());
		assertEquals(320.0, minHeight.getAsJsonObject("constraints").get("max").getAsDouble());
		assertEquals("/useStartHeight", minHeight.getAsJsonObject("condition").getAsJsonArray("paths")
				.get(0).getAsString());
		assertEquals("generation", editorSectionId(structureSections, "/startHeightMin"));

		Fixture plantFixture = fixture();
		JsonObject plantValues = new JsonObject();
		plantValues.addProperty("texture", "minecraft:poppy");
		plantValues.addProperty("suspiciousStewEffect", "SPEED");
		CommandOutcome plantCreated = plantFixture.service.execute(
				createElementCommand(uuid(68), "plant", "double_plant", plantValues), context);
		JsonArray plantSections = editorSections(plantFixture, plantCreated, uuid(69), context);
		JsonObject bottomTexture = editorField(plantSections, "/textureBottom");
		assertEquals("block", bottomTexture.get("resourceType").getAsString());
		assertEquals("/plantType", bottomTexture.getAsJsonObject("condition").getAsJsonArray("paths").get(0).getAsString());
		assertEquals("plantType %= double", bottomTexture.getAsJsonObject("condition").getAsJsonArray("expressions").get(0).getAsString());

		Fixture toolFixture = fixture();
		CommandOutcome toolCreated = toolFixture.service.execute(
				createElementCommand(uuid(64), "tool", "copper_hammer", new JsonObject()), context);
		JsonArray toolSections = editorSections(toolFixture, toolCreated, uuid(65), context);
		assertEquals("select", editorField(toolSections, "/renderType").get("control").getAsString());
		assertEquals("procedure_reference", editorField(toolSections, "/onCrafted").get("control").getAsString());
		assertEquals("events", editorSectionId(toolSections, "/onCrafted"));

		Fixture tradeFixture = fixture();
		CommandOutcome tradeCreated = tradeFixture.service.execute(
				createElementCommand(uuid(66), "villagertrade", "copper_trade", new JsonObject()), context);
		JsonArray tradeSections = editorSections(tradeFixture, tradeCreated, uuid(67), context);
		JsonObject profession = editorField(tradeSections, "/villagerProfession");
		assertEquals("element_reference", profession.get("control").getAsString());
		assertEquals("villagerprofession", profession.getAsJsonArray("referenceTypes").get(0).getAsString());
		JsonObject trades = editorField(tradeSections, "/trades");
		assertEquals("structured_list", trades.get("control").getAsString());
		JsonArray tradeFields = trades.getAsJsonArray("itemFields");
		assertEquals("element_reference", editorFieldInFlatList(tradeFields, "/price1").get("control").getAsString());
		assertEquals(1.0, editorFieldInFlatList(tradeFields, "/countPrice1").getAsJsonObject("constraints")
				.get("min").getAsDouble());
		assertEquals(0.05, trades.getAsJsonObject("itemTemplate").get("priceMultiplier").getAsDouble());
	}

	@Test void stage12AllWaveBAndCTypesExposeDomainDepthSections() {
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		List<String> types = List.of("projectile", "specialentity", "overlay", "feature", "structure", "fluid", "plant",
				"armor", "tool", "enchantment", "potion", "potioneffect", "damagetype", "attribute", "itemextension",
				"command", "gamerule", "keybind", "painting", "particle", "tab", "armortrim", "bannerpattern",
				"villagerprofession", "villagertrade", "code");
		int sequence = 70;
		for (String type : types) {
			Fixture fixture = fixture();
			JsonObject initialValues = new JsonObject();
			if (type.equals("specialentity")) initialValues.addProperty("entityTexture", "creator_boat");
			if (type.equals("armor")) initialValues.addProperty("armorTextureFile", "creator_armor");
			if (type.equals("plant")) {
				initialValues.addProperty("texture", "minecraft:poppy");
				initialValues.addProperty("suspiciousStewEffect", "SPEED");
			}
			CommandOutcome created = fixture.service.execute(
					createElementCommand(uuid(sequence++), type, "depth_" + type, initialValues), context);
			assertEquals("committed", created.result().status(), type + " minimal Stage 12 create should commit");
			if (type.equals("plant")) {
				UUID plantId = UUID.fromString(created.result().data().getAsJsonObject().getAsJsonObject("element")
						.get("id").getAsString());
				assertEquals(1, fixture.store.read(WORKSPACE_ID).orElseThrow().element(plantId).values()
						.get("dropAmount").getAsInt(), "a plant created without drop fields drops itself, not air");
			}
			JsonArray sections = editorSections(fixture, created, uuid(sequence++), context);
			assertTrue(sections.size() > 1, type + " should expose Stage 12 domain sections");
			Set<String> paths = new HashSet<>();
			for (JsonElement rawSection : sections) {
				for (JsonElement rawField : rawSection.getAsJsonObject().getAsJsonArray("fields")) {
					String path = rawField.getAsJsonObject().get("path").getAsString();
					assertTrue(paths.add(path), type + " projected duplicate field " + path);
				}
			}
			assertTrue(paths.size() > 3, type + " should expose more than identity-only fields");
		}
	}

	@Test void stage12GuiCreationUsesCanonicalCanvasDefaults() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		CommandOutcome created = fixture.service.execute(
				createElementCommand(uuid(26), "gui", "control_panel", new JsonObject()), context);
		assertEquals("committed", created.result().status());
		UUID elementId = UUID.fromString(created.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString());
		JsonObject values = fixture.store.read(WORKSPACE_ID).orElseThrow().element(elementId).values();
		assertEquals(0, values.get("type").getAsInt());
		assertEquals(176, values.get("width").getAsInt());
		assertEquals(166, values.get("height").getAsInt());
		assertEquals(0, values.get("inventoryOffsetX").getAsInt());
		assertEquals(0, values.get("inventoryOffsetY").getAsInt());
		assertTrue(values.get("renderBgLayer").getAsBoolean());
		assertFalse(values.get("doesPauseGame").getAsBoolean());
		assertTrue(values.getAsJsonArray("components").isEmpty());

		JsonObject payload = new JsonObject();
		payload.addProperty("elementId", elementId.toString());
		JsonArray sections = queryEditorSections(fixture, payload, uuid(27), context);
		assertEquals("components", editorSectionId(sections, "/components"));
		assertEquals("select", editorField(sections, "/type").get("control").getAsString());
	}

	@Test void stage12OverlayCreationUsesCanonicalWysiwygDefaultsAndSections() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		CommandOutcome created = fixture.service.execute(
				createElementCommand(uuid(41), "overlay", "copper_hud", new JsonObject()), context);
		assertEquals("committed", created.result().status());
		UUID elementId = UUID.fromString(created.result().data().getAsJsonObject().getAsJsonObject("element")
				.get("id").getAsString());
		JsonObject values = fixture.store.read(WORKSPACE_ID).orElseThrow().element(elementId).values();
		assertEquals("NORMAL", values.get("priority").getAsString());
		assertEquals("", values.get("baseTexture").getAsString());
		assertEquals("Ingame", values.get("overlayTarget").getAsString());
		assertTrue(values.get("displayCondition").isJsonNull());
		assertTrue(values.getAsJsonArray("components").isEmpty());
		JsonObject grid = values.getAsJsonObject("gridSettings");
		assertEquals(9, grid.get("spacingX").getAsInt());
		assertEquals(9, grid.get("spacingY").getAsInt());
		assertEquals(0, grid.get("offsetX").getAsInt());
		assertEquals(0, grid.get("offsetY").getAsInt());
		assertFalse(grid.get("snapOnGrid").getAsBoolean());

		JsonObject payload = new JsonObject();
		payload.addProperty("elementId", elementId.toString());
		JsonArray sections = queryEditorSections(fixture, payload, uuid(42), context);
		assertEquals("layout", editorSectionId(sections, "/gridSettings/spacingX"));
		assertEquals("components", editorSectionId(sections, "/components"));
		assertEquals("behavior", editorSectionId(sections, "/priority"));
		assertEquals("resources", editorSectionId(sections, "/baseTexture"));
		assertEquals("select", editorField(sections, "/priority").get("control").getAsString());
		assertEquals("procedure_reference", editorField(sections, "/displayCondition").get("control").getAsString());

		JsonArray changes = new JsonArray();
		JsonObject gridChange = new JsonObject();
		gridChange.addProperty("path", "/gridSettings/spacingX");
		gridChange.addProperty("value", 20);
		changes.add(gridChange);
		JsonObject textureChange = new JsonObject();
		textureChange.addProperty("path", "/baseTexture");
		textureChange.addProperty("value", "textures/gui/copper_hud.png");
		changes.add(textureChange);
		JsonObject previewPayload = new JsonObject();
		previewPayload.addProperty("elementId", elementId.toString());
		previewPayload.add("changes", changes);
		JsonObject preview = fixture.service.query(Query.of(uuid(43), WORKSPACE_ID,
				Operation.PREVIEW_MOD_ELEMENT_CHANGE, previewPayload), context).data().getAsJsonObject();
		JsonArray domains = preview.getAsJsonObject("generationImpact").getAsJsonArray("affectedDomains");
		assertTrue(domains.asList().stream().anyMatch(domain -> domain.getAsString().equals("ui_overlay")));
		assertTrue(domains.asList().stream().anyMatch(domain -> domain.getAsString().equals("client_resources")));
	}

	@Test void stage13ProcedureEditorProjectsSharedVariableResourceAndCallSymbols() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		JsonObject registryPayload = new JsonObject();
		registryPayload.addProperty("clientMutationId", uuid(938).toString());
		registryPayload.addProperty("registry", "variables");
		JsonObject variableEntry = new JsonObject();
		variableEntry.addProperty("name", "quest_score");
		variableEntry.addProperty("dataType", "number");
		variableEntry.addProperty("scope", "player_persistent");
		registryPayload.add("entry", variableEntry);
		CommandOutcome registryCreated = fixture.service.execute(Command.of(uuid(939), WORKSPACE_ID, 0,
				Operation.CREATE_REGISTRY_ENTRY, registryPayload), context);
		assertEquals("committed", registryCreated.result().status(), registryCreated.result().diagnostics().toString());
		String registryEntryId = registryCreated.result().data().getAsJsonObject().getAsJsonObject("entry")
				.get("id").getAsString();

		JsonObject initialValues = new JsonObject();
		initialValues.addProperty("procedurexml",
				"<xml xmlns=\"https://developers.google.com/blockly/xml\"><block type=\"event_trigger\">"
						+ "<field name=\"trigger\">no_ext_trigger</field></block></xml>");
		CommandOutcome created = fixture.service.execute(
				createTypedCommand(uuid(93), 1, "procedure", "stage13_symbols", initialValues), context);
		assertEquals("committed", created.result().status(), created.result().diagnostics().toString());
		String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString();

		JsonArray edits = new JsonArray();
		JsonObject variableFields = new JsonObject();
		variableFields.addProperty("VAR", "quest_score");
		edits.add(procedureAddNode(uuid(931), "variables_get_number", "value", variableFields));
		JsonObject writeFields = new JsonObject();
		writeFields.addProperty("VAR", "quest_score");
		edits.add(procedureAddNode(uuid(932), "variables_set_number", "statement", writeFields));
		JsonObject resourceFields = new JsonObject();
		resourceFields.addProperty("value", "minecraft:copper_ingot");
		edits.add(procedureAddNode(uuid(933), "mcitem_all", "value", resourceFields));
		JsonObject callFields = new JsonObject();
		callFields.addProperty("procedureId", "grant_quest_reward");
		edits.add(procedureAddNode(uuid(934), "call_procedure", "statement", callFields));

		JsonObject updatePayload = new JsonObject();
		updatePayload.addProperty("clientMutationId", uuid(935).toString());
		updatePayload.addProperty("elementId", elementId);
		updatePayload.add("edits", edits);
		CommandOutcome updated = fixture.service.execute(Command.of(uuid(936), WORKSPACE_ID, 2,
				Operation.UPDATE_PROCEDURE, updatePayload), context);
		assertEquals("committed", updated.result().status(), updated.result().diagnostics().toString());

		JsonObject queryPayload = new JsonObject();
		queryPayload.addProperty("elementId", elementId);
		var result = fixture.service.query(Query.of(uuid(937), WORKSPACE_ID, Operation.GET_PROCEDURE_EDITOR,
				queryPayload), context);
		assertEquals("succeeded", result.status(), result.diagnostics().toString());
		JsonObject symbols = result.data().getAsJsonObject().getAsJsonObject("symbols");
		assertEquals(2, symbols.getAsJsonArray("variables").size());
		assertEquals("quest_score", symbols.getAsJsonArray("variables").get(0).getAsJsonObject().get("name").getAsString());
		assertEquals("read", symbols.getAsJsonArray("variables").get(0).getAsJsonObject().get("access").getAsString());
		assertEquals(registryEntryId, symbols.getAsJsonArray("variables").get(0).getAsJsonObject()
				.get("registryEntryId").getAsString());
		assertEquals("player_persistent", symbols.getAsJsonArray("variables").get(0).getAsJsonObject()
				.get("scope").getAsString());
		assertEquals("write", symbols.getAsJsonArray("variables").get(1).getAsJsonObject().get("access").getAsString());
		assertEquals(1, symbols.getAsJsonArray("availableVariables").size());
		assertEquals(registryEntryId, symbols.getAsJsonArray("availableVariables").get(0).getAsJsonObject()
				.get("id").getAsString());
		assertEquals("minecraft:copper_ingot",
				symbols.getAsJsonArray("resources").get(0).getAsJsonObject().get("target").getAsString());
		assertEquals("grant_quest_reward",
				symbols.getAsJsonArray("calls").get(0).getAsJsonObject().get("target").getAsString());
		assertEquals(2, symbols.getAsJsonObject("stats").get("variableCount").getAsInt());
		assertEquals(1, symbols.getAsJsonObject("stats").get("resourceCount").getAsInt());
		assertEquals(1, symbols.getAsJsonObject("stats").get("callCount").getAsInt());
		JsonObject relationships = result.data().getAsJsonObject().getAsJsonObject("relationships");
		assertEquals(0, relationships.getAsJsonObject("stats").get("inboundCount").getAsInt());
		assertEquals(4, relationships.getAsJsonObject("stats").get("outboundCount").getAsInt());
		assertEquals(2, relationships.getAsJsonObject("stats").getAsJsonObject("byKind").get("variable").getAsInt());
		assertEquals(1, relationships.getAsJsonObject("stats").getAsJsonObject("byKind").get("resource").getAsInt());
		assertEquals(1, relationships.getAsJsonObject("stats").getAsJsonObject("byKind").get("procedure").getAsInt());
		assertTrue(relationships.getAsJsonArray("outbound").asList().stream().anyMatch(raw -> {
			JsonObject edge = raw.getAsJsonObject();
			return "resource".equals(edge.get("kind").getAsString())
					&& "minecraft:copper_ingot".equals(edge.get("targetName").getAsString());
		}));
	}

	@Test void procedureReturnPreviewBlocksGenerationButKeepsAnEditableDraft() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		UUID returnId = uuid(960), valueId = uuid(961);
		JsonObject values = new JsonObject();
		values.addProperty("procedurexml", "<xml><block type=\"event_trigger\"><field name=\"trigger\">no_ext_trigger</field><next>"
				+ "<block type=\"return_number\" id=\"" + returnId + "\"><value name=\"VALUE\"><block type=\"math_number\" id=\""
				+ valueId + "\"><field name=\"NUM\">17</field></block></value></block></next></block></xml>");
		var created = fixture.service.execute(createTypedCommand(uuid(962), 0, "procedure", "return_preview", values), context);
		assertEquals("committed", created.result().status());
		String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString();
		JsonObject replacement = new JsonObject(); replacement.addProperty("type", "text"); replacement.addProperty("kind", "value");
		JsonObject fields = new JsonObject(); fields.addProperty("TEXT", "not a number"); replacement.add("fields", fields);
		JsonObject edit = new JsonObject(); edit.addProperty("operation", "replace_node"); edit.addProperty("nodeId", valueId.toString()); edit.add("node", replacement);
		JsonArray edits = new JsonArray(); edits.add(edit);
		JsonObject payload = new JsonObject(); payload.addProperty("elementId", elementId); payload.add("edits", edits);
		var preview = fixture.service.query(Query.of(uuid(963), WORKSPACE_ID, Operation.PREVIEW_PROCEDURE_CHANGE, payload), context);
		JsonObject data = preview.data().getAsJsonObject();
		assertTrue(data.get("canSaveDraft").getAsBoolean());
		assertFalse(data.get("canGenerate").getAsBoolean());
		JsonObject diagnostic = data.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
		assertEquals("PROCEDURE_RETURN_TYPE_MISMATCH", diagnostic.get("code").getAsString());
		assertTrue(diagnostic.get("path").getAsString().endsWith("/nodes/" + returnId + "/ports/VALUE"));
		assertEquals(returnId.toString(), diagnostic.getAsJsonArray("actions").get(0).getAsJsonObject().get("target").getAsString());
		var updated = fixture.service.execute(Command.of(uuid(964), WORKSPACE_ID, 1, Operation.UPDATE_PROCEDURE, payload), context);
		assertEquals("committed", updated.result().status());
		assertEquals("invalid", updated.result().data().getAsJsonObject().getAsJsonObject("element").get("state").getAsString());
	}

	@Test void procedurePreviewExposesStableNodeAndPortNavigationAction() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		JsonObject initialValues = new JsonObject();
		initialValues.addProperty("procedurexml",
				"<xml xmlns=\"https://developers.google.com/blockly/xml\"><block type=\"event_trigger\">"
						+ "<field name=\"trigger\">no_ext_trigger</field></block></xml>");
		CommandOutcome created = fixture.service.execute(
				createTypedCommand(uuid(950), 0, "procedure", "procedure_node_diagnostic", initialValues), context);
		assertEquals("committed", created.result().status(), created.result().diagnostics().toString());
		String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString();

		UUID nodeId = uuid(951);
		JsonArray edits = new JsonArray();
		edits.add(procedureAddNode(nodeId, "call_procedure", "statement", new JsonObject()));
		JsonObject previewPayload = new JsonObject();
		previewPayload.addProperty("elementId", elementId);
		previewPayload.add("edits", edits);
		var preview = fixture.service.query(Query.of(uuid(952), WORKSPACE_ID,
				Operation.PREVIEW_PROCEDURE_CHANGE, previewPayload), context);
		assertEquals("succeeded", preview.status(), preview.diagnostics().toString());
		JsonObject diagnostic = preview.data().getAsJsonObject().getAsJsonArray("diagnostics").asList().stream()
				.map(raw -> raw.getAsJsonObject())
				.filter(item -> item.get("code").getAsString().equals("PROCEDURE_CALL_TARGET_REQUIRED"))
				.findFirst().orElseThrow();
		assertTrue(diagnostic.get("path").getAsString().contains("/nodes/" + nodeId + "/ports/procedureId"));
		JsonObject action = diagnostic.getAsJsonArray("actions").get(0).getAsJsonObject();
		assertEquals("open_procedure_node", action.get("kind").getAsString());
		assertEquals(nodeId.toString(), action.get("target").getAsString());
		assertEquals(nodeId.toString(), action.getAsJsonObject("payload").get("nodeId").getAsString());
		assertEquals("procedureId", action.getAsJsonObject("payload").get("port").getAsString());
	}

	@Test void taskStartAndContentMutationAreOrderedByTheWorkspaceLock() throws Exception {
		RevisionedWorkspaceStore store = registeredStore();
		BlockingTaskGateway gateway = new BlockingTaskGateway();
		WorkspaceApplicationService service = new WorkspaceApplicationService(store, gateway, CLOCK,
				new SequentialIds());
		JsonObject taskPayload = new JsonObject();
		taskPayload.addProperty("clientMutationId", uuid(12).toString());
		taskPayload.addProperty("scope", "workspace");
		Command build = Command.of(uuid(13), WORKSPACE_ID, 0, Operation.BUILD_WORKSPACE, taskPayload);
		ExecutorService executor = Executors.newFixedThreadPool(2);
		try {
			Future<CommandOutcome> buildFuture = executor.submit(() -> service.execute(build,
					new RequestContext(Actor.UI, PermissionProfile.WORKSPACE)));
			assertTrue(gateway.entered.await(2, TimeUnit.SECONDS));
			Future<CommandOutcome> createFuture = executor.submit(() -> service.execute(
					createCommand(uuid(14), "trail_marker"),
					new RequestContext(Actor.HEADLESS, PermissionProfile.WORKSPACE)));

			assertFalse(createFuture.isDone());
			gateway.release.countDown();

			CommandOutcome buildOutcome = buildFuture.get(2, TimeUnit.SECONDS);
			CommandOutcome createOutcome = createFuture.get(2, TimeUnit.SECONDS);
			assertEquals("accepted", buildOutcome.result().status());
			assertEquals("committed", createOutcome.result().status());
			assertTrue(buildOutcome.events().getFirst().sequence() < createOutcome.events().getFirst().sequence());
		} finally {
			gateway.release.countDown();
			executor.shutdownNow();
		}
	}

	@Test void commandEnvelopeSerializesToUiCoreWireNames() {
		Command command = createCommand(uuid(9), "signal_lantern");
		JsonObject json = GSON.toJsonTree(command).getAsJsonObject();
		assertEquals("command", json.get("messageType").getAsString());
		assertEquals(UiCore.SCHEMA_VERSION, json.get("schemaVersion").getAsString());
		assertEquals("create_mod_element", json.get("operation").getAsString());
	}

	@Test void wireSerializerKeepsRequiredNullResultProperties() {
		Fixture fixture = fixture();
		CommandOutcome outcome = fixture.service.execute(createCommand(uuid(92), "signal_lantern"),
				new RequestContext(Actor.UI, PermissionProfile.WORKSPACE));
		JsonObject json = GSON.toJsonTree(outcome.result()).getAsJsonObject();

		assertTrue(json.has("recoveryPointId") && json.get("recoveryPointId").isJsonNull());
		assertTrue(json.has("task") && json.get("task").isJsonNull());
		assertTrue(json.has("conflict") && json.get("conflict").isJsonNull());
		assertTrue(json.has("denial") && json.get("denial").isJsonNull());
	}

	@Test void persistedValidatedCreateIsImmediatelyValidAndWorkspaceIsClean() {
		Fixture fixture = fixture();
		RequestContext context = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
		CommandOutcome outcome = fixture.service.execute(createCommand(uuid(93), "signal_lantern"), context);
		assertEquals("committed", outcome.result().status());

		var workbench = fixture.service.query(Query.of(uuid(94), WORKSPACE_ID, Operation.GET_WORKBENCH,
				new JsonObject()), context);
		assertEquals("succeeded", workbench.status());
		JsonObject data = workbench.data().getAsJsonObject();
		assertFalse(data.getAsJsonObject("workspace").get("dirty").getAsBoolean());
		assertEquals(1, data.getAsJsonObject("elementCounts").get("valid").getAsInt());
		assertEquals(0, data.getAsJsonObject("elementCounts").get("draft").getAsInt());
		assertEquals("valid", data.getAsJsonArray("recentElements").get(0).getAsJsonObject()
				.get("state").getAsString());
	}

	private static Command createCommand(UUID requestId, String name) {
		return createElementCommand(requestId, "block", name, new JsonObject());
	}

	private static Command createElementCommand(UUID requestId, String type, String name, JsonObject initialValues) {
		JsonObject payload = new JsonObject();
		payload.addProperty("clientMutationId", uuid(requestId.variant() + 20).toString());
		payload.addProperty("elementType", type);
		payload.addProperty("name", name);
		payload.add("initialValues", initialValues.deepCopy());
		return Command.of(requestId, WORKSPACE_ID, 0, Operation.CREATE_MOD_ELEMENT, payload);
	}

	private static JsonObject procedureAddNode(UUID id, String type, String kind, JsonObject fields) {
		JsonObject node = new JsonObject();
		node.addProperty("id", id.toString());
		node.addProperty("type", type);
		node.addProperty("kind", kind);
		node.addProperty("x", 120);
		node.addProperty("y", 120);
		node.add("fields", fields.deepCopy());
		node.add("inputs", new JsonObject());
		node.add("next", com.google.gson.JsonNull.INSTANCE);
		node.addProperty("unknown", false);
		JsonObject edit = new JsonObject();
		edit.addProperty("operation", "add_node");
		edit.add("node", node);
		return edit;
	}

	private static Command createTypedCommand(UUID requestId, long expectedRevision, String type, String name,
			JsonObject initialValues) {
		JsonObject payload = new JsonObject();
		payload.addProperty("clientMutationId", uuid(500 + expectedRevision).toString());
		payload.addProperty("elementType", type);
		payload.addProperty("name", name);
		payload.add("initialValues", initialValues.deepCopy());
		return Command.of(requestId, WORKSPACE_ID, expectedRevision, Operation.CREATE_MOD_ELEMENT, payload);
	}

	private static JsonObject findEditorField(JsonObject editor, String path) {
		for (var sectionRaw : editor.getAsJsonArray("sections")) {
			for (var fieldRaw : sectionRaw.getAsJsonObject().getAsJsonArray("fields")) {
				JsonObject field = fieldRaw.getAsJsonObject();
				if (field.get("path").getAsString().equals(path)) return field;
			}
		}
		return null;
	}

	private static boolean editorFieldHasOption(JsonObject field, String value) {
		for (var raw : field.getAsJsonArray("options")) {
			if (value.equals(raw.getAsJsonObject().get("value").getAsString())) return true;
		}
		return false;
	}

	private static JsonObject editorField(JsonArray sections, String path) {
		for (var rawSection : sections) {
			for (var rawField : rawSection.getAsJsonObject().getAsJsonArray("fields")) {
				JsonObject field = rawField.getAsJsonObject();
				if (path.equals(field.get("path").getAsString())) return field;
			}
		}
		throw new AssertionError("Editor field not found: " + path);
	}

	private static JsonObject editorFieldInFlatList(JsonArray fields, String path) {
		for (JsonElement rawField : fields) {
			JsonObject field = rawField.getAsJsonObject();
			if (path.equals(field.get("path").getAsString())) return field;
		}
		throw new AssertionError("Editor item field not found: " + path);
	}

	private static JsonArray editorSections(Fixture fixture, CommandOutcome created, UUID queryId,
			RequestContext context) {
		assertEquals("committed", created.result().status());
		String elementId = created.result().data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString();
		JsonObject payload = new JsonObject();
		payload.addProperty("elementId", elementId);
		return queryEditorSections(fixture, payload, queryId, context);
	}

	private static JsonArray queryEditorSections(Fixture fixture, JsonObject payload, UUID queryId,
			RequestContext context) {
		var result = fixture.service.query(Query.of(queryId, WORKSPACE_ID, Operation.GET_MOD_ELEMENT_EDITOR, payload), context);
		assertEquals("succeeded", result.status(), () -> "editor query diagnostics=" + result.diagnostics());
		return result.data().getAsJsonObject().getAsJsonArray("sections");
	}

	private static String editorSectionId(JsonArray sections, String path) {
		for (var rawSection : sections) {
			JsonObject section = rawSection.getAsJsonObject();
			for (var rawField : section.getAsJsonArray("fields")) {
				if (path.equals(rawField.getAsJsonObject().get("path").getAsString()))
					return section.get("id").getAsString();
			}
		}
		throw new AssertionError("Editor section not found for field: " + path);
	}

	private static Fixture fixture() {
		RevisionedWorkspaceStore store = registeredStore();
		SequentialIds supplier = new SequentialIds();
		InMemoryWorkspaceTaskGateway tasks = new InMemoryWorkspaceTaskGateway(CLOCK, supplier);
		return new Fixture(store, new WorkspaceApplicationService(store, tasks, CLOCK, supplier));
	}

	private static RevisionedWorkspaceStore registeredStore() {
		RevisionedWorkspaceStore store = new RevisionedWorkspaceStore();
		JsonObject generator = new JsonObject();
		generator.addProperty("id", "fabric-1.21.1");
		generator.addProperty("loader", "fabric");
		generator.addProperty("minecraftVersion", "1.21.1");
		generator.addProperty("displayName", "Fabric 1.21.1");
		generator.addProperty("state", "ready");
		store.register(new WorkspaceState(WORKSPACE_ID, "Copper Trails", "mod", 0, false, generator,
				new JsonObject(), List.of()));
		return store;
	}

	private static UUID uuid(long suffix) {
		return UUID.fromString("00000000-0000-4000-8000-" + String.format("%012d", suffix));
	}

	private record Fixture(RevisionedWorkspaceStore store, WorkspaceApplicationService service) {
	}

	private static final class SequentialIds implements Supplier<UUID> {
		private final Queue<UUID> ids = new ArrayDeque<>();

		private SequentialIds() {
			for (int index = 100; index < 180; index++)
				ids.add(uuid(index));
		}

		@Override public synchronized UUID get() {
			return ids.remove();
		}
	}

	private static final class BlockingTaskGateway implements WorkspaceTaskGateway {
		private final CountDownLatch entered = new CountDownLatch(1);
		private final CountDownLatch release = new CountDownLatch(1);
		private final InMemoryWorkspaceTaskGateway delegate = new InMemoryWorkspaceTaskGateway(CLOCK,
				new SequentialIds());

		@Override public JsonObject start(UUID workspaceId, Operation operation, JsonObject payload) {
			entered.countDown();
			try {
				if (!release.await(2, TimeUnit.SECONDS))
					throw new IllegalStateException("Timed out waiting to release task start");
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(exception);
			}
			return delegate.start(workspaceId, operation, payload);
		}

		@Override public Optional<JsonObject> find(UUID workspaceId, UUID taskId) {
			return delegate.find(workspaceId, taskId);
		}

		@Override public List<JsonObject> active(UUID workspaceId) {
			return delegate.active(workspaceId);
		}

		@Override public Optional<JsonObject> cancel(UUID workspaceId, UUID taskId) {
			return delegate.cancel(workspaceId, taskId);
		}
	}

	private static final class DatagenTaskGateway implements WorkspaceTaskGateway {
		private static final UUID TASK_ID = UUID.fromString("00000000-0000-4000-8000-000000000099");
		private boolean published;
		private boolean rolledBack;
		private boolean completed;

		@Override public JsonObject start(UUID workspaceId, Operation operation, JsonObject payload) {
			throw new UnsupportedOperationException();
		}

		@Override public Optional<JsonObject> find(UUID workspaceId, UUID taskId) {
			return Optional.empty();
		}

		@Override public List<JsonObject> active(UUID workspaceId) {
			return List.of();
		}

		@Override public Optional<JsonObject> cancel(UUID workspaceId, UUID taskId) {
			return Optional.empty();
		}

		@Override public JsonObject publishDatagen(UUID workspaceId, UUID taskId, JsonObject payload) {
			assertEquals(TASK_ID, taskId);
			published = true;
			JsonObject data = new JsonObject();
			data.addProperty("taskId", taskId.toString());
			data.addProperty("manifestHash", "a".repeat(64));
			var changed = new JsonArray();
			changed.add("src/generated/resources/data/copper_trails/generated.json");
			data.add("changedPaths", changed);
			return data;
		}

		@Override public void completeDatagenPublish(UUID workspaceId, UUID taskId) {
			completed = true;
		}

		@Override public void rollbackDatagenPublish(UUID workspaceId, UUID taskId) {
			rolledBack = true;
		}
	}
}
