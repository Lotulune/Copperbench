package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.application.StructuredElementDefaults;
import dev.copperbench.core.application.WorkspaceTaskGateway;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.CommandResult;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.contract.UiCore.Query;
import dev.copperbench.core.contract.UiCore.QueryResult;
import dev.copperbench.core.contract.UiCore.Severity;
import dev.copperbench.core.workspace.ProductMetadataManager;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.ModElementType;
import net.mcreator.element.parts.procedure.LogicProcedure;
import net.mcreator.element.parts.procedure.Procedure;
import net.mcreator.element.types.Tool;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.ModElement;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A procedure reference that names no procedure used to be stored without a word, and the templates then left its
 * trigger out of the generated source (2026-12-09 trial: a sword whose on-hit procedure did not exist).
 */
class ProcedureReferencePersistenceTest {
	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@ParameterizedTest @ValueSource(strings = {"fabric-1.21.1", "neoforge-1.21.1"})
	void creatingASwordWithAnUnknownOnHitProcedureIsRejectedAndSavesNothing(String generator) throws Exception {
		try (Workspace workspace = workspace(generator, "unknown_on_hit"); var session = session(workspace)) {
			Path folder = workspace.getWorkspaceFolder().toPath();
			workspace.getFileManager().saveWorkspaceDirectlyAndWait();
			byte[] document = Files.readAllBytes(workspace.getFileManager().getWorkspaceFile().toPath());
			Map<Path, byte[]> before = bytes(folder.resolve("src"));

			CommandResult result = create(session, 0, "tool", "burning_sword",
					"{\"toolType\":\"Sword\",\"onEntityHitWith\":\"burn_target\"}");

			assertRejected(result, "/initialValues/onEntityHitWith", "burn_target");
			assertTrue(workspace.getModElements().isEmpty());
			assertFalse(Files.exists(folder.resolve("elements/burning_sword.mod.json")));
			assertArrayEquals(document, Files.readAllBytes(workspace.getFileManager().getWorkspaceFile().toPath()));
			Map<Path, byte[]> after = bytes(folder.resolve("src"));
			assertEquals(before.keySet(), after.keySet());
			before.forEach((path, content) -> assertArrayEquals(content, after.get(path), path.toString()));

			// The message names the fix, so following it makes the same request succeed.
			assertEquals("committed", create(session, 0, "procedure", "burn_target", "{}").status());
			CommandResult fixed = create(session, 1, "tool", "burning_sword",
					"{\"toolType\":\"Sword\",\"onEntityHitWith\":\"burn_target\"}");
			assertEquals("committed", fixed.status(), fixed.diagnostics().toString());
			assertCallsProcedure(workspace, "burning_sword", "burn_targetProcedure.execute(");
		}
	}

	@Test void updatesAndAliasSpellingsAreCheckedWithTheirFieldPath() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "updates"); var session = session(workspace)) {
			assertRejected(create(session, 0, "tool", "sword",
					"{\"toolType\":\"Sword\",\"fields\":{\"onEntityHitWith\":\"missing\"}}"),
					"/initialValues/fields/onEntityHitWith", "missing");
			CommandResult created = create(session, 0, "tool", "sword", "{\"toolType\":\"Sword\"}");
			assertEquals("committed", created.status(), created.diagnostics().toString());
			UUID sword = elementId(created);

			for (String name : new String[] {"missing", "CUSTOM:missing", "sword"}) {
				CommandResult rejected = update(session, 1, sword, "/onEntityHitWith", "\"" + name + "\"");
				assertRejected(rejected, "/elements/" + sword + "/onEntityHitWith", name.replace("CUSTOM:", ""));
				assertEquals(1, rejected.newRevision());
			}
			assertFalse(Files.readString(workspace.getWorkspaceFolder().toPath().resolve("elements/sword.mod.json"))
					.contains("missing"));

			// Clearing a reference, and the empty spellings upstream treats as "none", stay accepted.
			long revision = 1;
			for (String none : new String[] {"null", "\"\"", "\"null\""}) {
				CommandResult cleared = update(session, revision, sword, "/onEntityHitWith", none);
				assertEquals("committed", cleared.status(), none + ": " + cleared.diagnostics());
				revision = cleared.newRevision();
			}
		}
	}

	@Test void returnValueProceduresMustReturnTheTypeTheFieldReads() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "return_types"); var session = session(workspace)) {
			assertEquals("committed", procedure(session, 0, "runs", "").status());
			assertEquals("committed", procedure(session, 1, "is_lit", LOGIC).status());
			assertEquals("committed", procedure(session, 2, "level", NUMBER).status());
			// Cold workspaces have not generated their procedures yet, so upstream has not recorded return_type.
			for (String name : new String[] {"runs", "is_lit", "level"})
				workspace.getModElementByName(name).putMetadata("return_type", null);

			for (String wrong : new String[] {"missing", "runs", "level"})
				assertRejected(create(session, 3, "tool", "lantern", "{\"toolType\":\"Sword\",\"glowCondition\":{\"name\":\""
						+ wrong + "\",\"fixedValue\":false}}"), "/initialValues/glowCondition/name", wrong);
			CommandResult lantern = create(session, 3, "tool", "lantern",
					"{\"toolType\":\"Sword\",\"glowCondition\":{\"name\":\"is_lit\",\"fixedValue\":false}}");
			assertEquals("committed", lantern.status(), lantern.diagnostics().toString());

			for (String wrong : new String[] {"missing", "is_lit"})
				assertRejected(create(session, 4, "block", "lamp",
						"{\"luminance\":{\"name\":\"" + wrong + "\",\"fixedValue\":0}}"), "/initialValues/luminance/name", wrong);
			CommandResult lamp = create(session, 4, "block", "lamp", "{\"luminance\":{\"name\":\"level\",\"fixedValue\":0}}");
			assertEquals("committed", lamp.status(), lamp.diagnostics().toString());
			assertEquals("committed", update(session, 5, elementId(lamp), "/luminance/fixedValue", "3").status());
		}
	}

	@Test void referencesInsideMapsListsAndComponentsAreChecked() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "nested"); var session = session(workspace)) {
			assertRejected(create(session, 0, "item", "gauge", "{\"customProperties\":{\"fill\":\"missing\"}}"),
					"/initialValues/customProperties/fill", "missing");
			String panel = """
					{"type":0,"width":100,"height":100,"components":[{"type":"button","data":{"name":"go","text":"Go",
					"x":0,"y":0,"width":20,"height":20,"isUndecorated":false,"onClick":"missing"}}]}
					""";
			assertRejected(create(session, 0, "gui", "panel", panel),
					"/initialValues/components/0/data/onClick", "missing");
			assertRejected(create(session, 0, "projectile", "dart", "{\"onHitsEntity\":\"missing\"}"),
					"/initialValues/onHitsEntity", "missing");
		}
	}

	@ParameterizedTest @ValueSource(strings = {"fabric-1.21.1", "neoforge-1.21.1"})
	void aPlanMayCreateTheProcedureAfterTheElementThatNeedsIt(String generator) throws Exception {
		try (Workspace workspace = workspace(generator, "planned"); var session = session(workspace)) {
			String sword = "{\"toolType\":\"Sword\",\"onEntityHitWith\":\"burn_target\"}";
			QueryResult rejected = plan(session, 0, createStep("tool", "burning_sword", sword));
			assertEquals("failed", rejected.status());
			assertEquals("FIELD_REFERENCE_INVALID", rejected.diagnostics().getFirst().code(), rejected.diagnostics().toString());
			assertTrue(rejected.diagnostics().getFirst().path().endsWith("/onEntityHitWith"), rejected.diagnostics().toString());

			QueryResult accepted = plan(session, 0, createStep("tool", "burning_sword", sword),
					createStep("procedure", "burn_target", "{}"));
			assertEquals("succeeded", accepted.status(), accepted.diagnostics().toString());
			var payload = new JsonObject();
			payload.add("plan", accepted.data().deepCopy());
			CommandResult applied = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), 0,
					Operation.APPLY_WORKSPACE_PLAN, payload)).result();
			assertEquals("committed", applied.status(), applied.diagnostics().toString());
			assertCallsProcedure(workspace, "burning_sword", "burn_targetProcedure.execute(");
		}
	}

	@Test void generationRefusesStoredReferencesThatNameNoProcedure() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "stored")) {
			var element = new ModElement(workspace, "old_sword", ModElementType.TOOL);
			workspace.addModElement(element);
			Tool tool = (Tool) StructuredElementDefaults.forType("tool", element, workspace, "Old Sword");
			tool.toolType = "Sword";
			tool.onEntityHitWith = new Procedure("deleted_effect");
			workspace.getModElementManager().storeModElement(tool);
			assertRefusesToGenerate(workspace, "old_sword /onEntityHitWith", "deleted_effect");

			tool.onEntityHitWith = null;
			tool.glowCondition = new LogicProcedure("deleted_check", false);
			workspace.getModElementManager().storeModElement(tool);
			assertRefusesToGenerate(workspace, "old_sword /glowCondition/name", "deleted_check");
		}
	}

	@Test void deletingAReferencedProcedureWarnsAndGenerationThenNamesTheField() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "deleted"); var session = session(workspace)) {
			CommandResult procedure = create(session, 0, "procedure", "burn_target", "{}");
			CommandResult sword = create(session, 1, "tool", "burning_sword",
					"{\"toolType\":\"Sword\",\"onEntityHitWith\":\"burn_target\"}");
			assertEquals("committed", sword.status(), sword.diagnostics().toString());
			CommandResult unused = create(session, 2, "procedure", "unused", "{}");
			CommandResult quiet = delete(session, 3, elementId(unused));
			assertEquals("committed", quiet.status());
			assertTrue(quiet.diagnostics().isEmpty(), quiet.diagnostics().toString());

			CommandResult deleted = delete(session, 4, elementId(procedure));
			assertEquals("committed", deleted.status(), deleted.diagnostics().toString());
			assertEquals(1, deleted.diagnostics().size(), deleted.diagnostics().toString());
			var warning = deleted.diagnostics().getFirst();
			assertEquals("WORKSPACE_REFERENCE_DANGLING", warning.code());
			assertEquals(Severity.WARNING, warning.severity());
			assertEquals("/elements/" + elementId(sword) + "/onEntityHitWith", warning.path());
			assertEquals(elementId(sword), warning.elementId());
			assertRefusesToGenerate(workspace, "burning_sword /onEntityHitWith", "burn_target");

			// The stale reference also stops the next edit, until that edit removes it.
			assertRejected(update(session, 5, elementId(sword), "/enchantability", "3"),
					"/elements/" + elementId(sword) + "/onEntityHitWith", "burn_target");
			CommandResult cleared = update(session, 5, elementId(sword), "/onEntityHitWith", "null");
			assertEquals("committed", cleared.status(), cleared.diagnostics().toString());
		}
	}

	private static final String LOGIC = "<block type=\"return_logic\"><value name=\"return\"><block type=\"logic_boolean\">"
			+ "<field name=\"BOOL\">TRUE</field></block></value></block>";
	private static final String NUMBER = "<block type=\"return_number\"><value name=\"return\"><block type=\"math_number\">"
			+ "<field name=\"NUM\">7</field></block></value></block>";

	private static CommandResult procedure(MCreatorWorkspaceSession session, long revision, String name, String body) {
		var values = new JsonObject();
		values.addProperty("procedurexml", "<xml xmlns=\"https://developers.google.com/blockly/xml\"><block type=\"event_trigger\""
				+ " deletable=\"false\" x=\"40\" y=\"40\"><field name=\"trigger\">no_ext_trigger</field>"
				+ (body.isEmpty() ? "" : "<next>" + body + "</next>") + "</block></xml>");
		return create(session, revision, "procedure", name, values.toString());
	}

	private static void assertRejected(CommandResult result, String path, String name) {
		assertEquals("rejected", result.status(), result.diagnostics().toString());
		var diagnostic = result.diagnostics().getFirst();
		assertEquals("FIELD_REFERENCE_INVALID", diagnostic.code(), result.diagnostics().toString());
		assertEquals(path, diagnostic.path(), result.diagnostics().toString());
		assertTrue(diagnostic.message().toString().contains(name), diagnostic.message().toString());
	}

	private static void assertRefusesToGenerate(Workspace workspace, String field, String name) throws Exception {
		workspace.getFileManager().saveWorkspaceDirectlyAndWait();
		var state = new MCreatorWorkspaceStateMapper().map(workspace,
				new ProductMetadataManager.Metadata(1, UUID.randomUUID(), 0));
		var store = new RevisionedWorkspaceStore();
		store.register(state);
		var failure = assertThrows(WorkspaceTaskGateway.GenerationPreparationException.class,
				() -> new MCreatorGenerationPreparation(workspace, store).prepare(state,
						workspace.getWorkspaceFolder().toPath(), Operation.GENERATE_WORKSPACE, ignored -> { }));
		assertEquals("FIELD_REFERENCE_INVALID", failure.code());
		assertTrue(failure.getMessage().contains(field) && failure.getMessage().contains(name), failure.getMessage());
	}

	private static CommandResult create(MCreatorWorkspaceSession session, long revision, String type, String name,
			String values) {
		return session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), revision,
				Operation.CREATE_MOD_ELEMENT, createPayload(type, name, values))).result();
	}

	private static CommandResult update(MCreatorWorkspaceSession session, long revision, UUID id, String path, String value) {
		var payload = new JsonObject();
		payload.addProperty("elementId", id.toString());
		payload.add("changes", JsonParser.parseString("[{\"path\":\"" + path + "\",\"value\":" + value + "}]"));
		return session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), revision,
				Operation.UPDATE_MOD_ELEMENT, payload)).result();
	}

	private static CommandResult delete(MCreatorWorkspaceSession session, long revision, UUID id) {
		var payload = new JsonObject();
		payload.addProperty("elementId", id.toString());
		return session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), revision,
				Operation.DELETE_MOD_ELEMENT, payload)).result();
	}

	private static QueryResult plan(MCreatorWorkspaceSession session, long revision, JsonObject... steps) {
		var operations = new JsonArray();
		for (JsonObject step : steps) operations.add(step);
		var request = new JsonObject();
		request.addProperty("expectedRevision", revision);
		request.addProperty("idempotencyKey", "procedure-references-" + steps.length);
		request.add("operations", operations);
		return session.uiEntry().query(Query.of(UUID.randomUUID(), session.workspaceId(),
				Operation.PLAN_WORKSPACE_CHANGES, request));
	}

	private static JsonObject createStep(String type, String name, String values) {
		var step = new JsonObject();
		step.addProperty("operation", "create_mod_element");
		step.add("payload", createPayload(type, name, values));
		return step;
	}

	private static JsonObject createPayload(String type, String name, String values) {
		var payload = new JsonObject();
		payload.addProperty("elementType", type);
		payload.addProperty("name", name);
		payload.add("initialValues", JsonParser.parseString(values));
		return payload;
	}

	private static UUID elementId(CommandResult result) {
		return UUID.fromString(result.data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString());
	}

	private static void assertCallsProcedure(Workspace workspace, String name, String call) throws Exception {
		String source = generated(workspace, name);
		assertTrue(source.contains(call), source);
	}

	private static String generated(Workspace workspace, String name) throws Exception {
		var source = new StringBuilder();
		for (File file : workspace.getModElementByName(name).getAssociatedFiles())
			if (file.getName().endsWith(".java")) source.append(Files.readString(file.toPath()));
		return source.toString();
	}

	private MCreatorWorkspaceSession session(Workspace workspace) throws Exception {
		return MCreatorWorkspaceSession.attach(workspace,
				store -> new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID), Clock.systemUTC(),
				UUID::randomUUID);
	}

	private Workspace workspace(String generator, String name) throws Exception {
		var settings = new WorkspaceSettings(name);
		settings.setModName("Procedure References");
		settings.setVersion("1.0.0");
		settings.setCurrentGenerator(generator);
		Files.createDirectories(root.resolve(name));
		Workspace workspace = Workspace.createWorkspace(root.resolve(name).resolve(name + ".mcreator").toFile(), settings);
		assertTrue(workspace.getGenerator().generateBase());
		return workspace;
	}

	private static Map<Path, byte[]> bytes(Path directory) throws Exception {
		Map<Path, byte[]> result = new LinkedHashMap<>();
		try (var paths = Files.walk(directory)) {
			for (Path path : paths.filter(Files::isRegularFile).sorted().toList()) result.put(path, Files.readAllBytes(path));
		}
		return result;
	}
}
