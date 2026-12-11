package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Entries removed from the workspace's own maps (language keys, element values, pending generation names) must also
 * leave the saved {@code .mcreator}, or the next open loads them again.
 */
class SavedWorkspaceRemovalTest {
	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void deletingAnElementRemovesItsLanguageKeysFromTheSavedWorkspace() throws Exception {
		var store = new AtomicReference<RevisionedWorkspaceStore>();
		try (Workspace workspace = workspace("deleted_keys");
		     var session = attach(workspace, store)) {
			var created = execute(session, 0, Operation.CREATE_MOD_ELEMENT, json("""
					{"elementType":"item","name":"ruby_gem","initialValues":{"name":"Ruby Gem"}}"""));
			String key = workspace.getLanguageMap().get("en_us").keySet().stream()
					.filter(candidate -> candidate.endsWith(".ruby_gem")).findFirst()
					.orElseThrow(() -> new AssertionError("No language key: " + workspace.getLanguageMap()));
			assertTrue(savedLanguage(workspace).has(key), savedLanguage(workspace).toString());

			JsonObject delete = new JsonObject();
			delete.addProperty("elementId", elementId(created));
			execute(session, 1, Operation.DELETE_MOD_ELEMENT, delete);

			assertFalse(workspace.getLanguageMap().get("en_us").containsKey(key));
			assertFalse(savedLanguage(workspace).has(key), "Saved language_map kept " + key + ": " + savedLanguage(workspace));
			assertFalse(languageRegistryKeys(store.get(), session.workspaceId()).contains(key));
		}
	}

	@Test void deletedLanguageRegistryEntriesStayDeletedInTheSavedWorkspace() throws Exception {
		var store = new AtomicReference<RevisionedWorkspaceStore>();
		try (Workspace workspace = workspace("deleted_entry");
		     var session = attach(workspace, store)) {
			var created = execute(session, 0, Operation.CREATE_REGISTRY_ENTRY, json("""
					{"clientMutationId":"%s","registry":"languageKeys",
					"entry":{"key":"gui.deleted_entry.hint","translations":{"en_us":"Hint","de_de":"Hinweis"}}}"""
					.formatted(UUID.randomUUID())));
			assertEquals("Hint", savedLanguage(workspace).get("gui.deleted_entry.hint").getAsString());

			JsonObject delete = new JsonObject();
			delete.addProperty("clientMutationId", UUID.randomUUID().toString());
			delete.addProperty("entryId", created.getAsJsonObject("entry").get("id").getAsString());
			execute(session, 1, Operation.DELETE_REGISTRY_ENTRY, delete);

			JsonObject saved = savedWorkspace(workspace).getAsJsonObject("language_map");
			assertFalse(saved.getAsJsonObject("en_us").has("gui.deleted_entry.hint"), saved.toString());
			assertFalse(saved.has("de_de") && saved.getAsJsonObject("de_de").has("gui.deleted_entry.hint"),
					saved.toString());
		}
	}

	@Test void customPropertiesRemovedByAnUpdateStayRemovedAfterReopening() throws Exception {
		var store = new AtomicReference<RevisionedWorkspaceStore>();
		Path document;
		try (Workspace workspace = workspace("removed_property");
		     var session = attach(workspace, store)) {
			document = workspace.getFileManager().getWorkspaceFile().toPath();
			long revision = 0;
			for (String name : List.of("state_property", "mode_property", "click_procedure"))
				execute(session, revision++, Operation.CREATE_MOD_ELEMENT, json("""
						{"elementType":"procedure","name":"%s","initialValues":{}}""".formatted(name)));
			var created = execute(session, revision++, Operation.CREATE_MOD_ELEMENT, json("""
					{"elementType":"item","name":"amber_gem","initialValues":{"fields":{
					"customProperties":{"state":"state_property","mode":"mode_property"},
					"onRightClickedInAir":"click_procedure"}}}"""));
			assertTrue(savedDefinition(document, "amber_gem").getAsJsonObject("customProperties").has("mode"));
			assertTrue(savedDefinition(document, "amber_gem").toString().contains("click_procedure"));

			JsonObject update = new JsonObject();
			update.addProperty("elementId", elementId(created));
			update.add("changes", json("""
					{"changes":[{"path":"/fields/customProperties","value":{"state":"state_property"}},
					{"path":"/fields/onRightClickedInAir","value":null}]}""").getAsJsonArray("changes"));
			execute(session, revision, Operation.UPDATE_MOD_ELEMENT, update);

			JsonObject definition = savedDefinition(document, "amber_gem");
			JsonObject properties = definition.getAsJsonObject("customProperties");
			assertFalse(properties.has("mode"), "Saved definition kept a removed property: " + properties);
			assertTrue(properties.has("state"), properties.toString());
			assertFalse(definition.toString().contains("click_procedure"), "Saved definition kept a cleared procedure");
			String values = savedValues(workspace, "amber_gem").toString();
			assertFalse(values.contains("mode_property") || values.contains("click_procedure"),
					"Saved element values kept removed data: " + values);
		}
		try (Workspace reopened = Workspace.readFromFS(document.toFile(), null)) {
			var item = (net.mcreator.element.types.Item) reopened.getModElementByName("amber_gem").getGeneratableElement();
			assertEquals(List.of("state"), List.copyOf(item.customProperties.keySet()));
			assertTrue(item.onRightClickedInAir == null || item.onRightClickedInAir.getName() == null,
					"The cleared procedure came back after reopening");
		}
	}

	@Test void pendingGenerationDoesNotListDeletedElements() throws Exception {
		var store = new AtomicReference<RevisionedWorkspaceStore>();
		try (Workspace workspace = workspace("pending_names")) {
			// A cold workspace (dependencies not prepared yet) records what the next preparation must generate.
			var pending = new LinkedHashMap<String, Object>();
			pending.put("files", new LinkedHashMap<>());
			pending.put("elements", List.of());
			workspace.putMetadata(MCreatorGenerationPreparation.PENDING, pending);
			workspace.getFileManager().saveWorkspaceDirectlyAndWait();
			try (var session = attach(workspace, store)) {
				var kept = execute(session, 0, Operation.CREATE_MOD_ELEMENT, json("""
						{"elementType":"item","name":"kept_gem","initialValues":{"name":"Kept Gem"}}"""));
				var removed = execute(session, 1, Operation.CREATE_MOD_ELEMENT, json("""
						{"elementType":"item","name":"removed_gem","initialValues":{"name":"Removed Gem"}}"""));
				assertEquals(List.of("kept_gem", "removed_gem"), pendingElements(workspace));

				JsonObject delete = new JsonObject();
				delete.addProperty("elementId", elementId(removed));
				execute(session, 2, Operation.DELETE_MOD_ELEMENT, delete);
				assertEquals(List.of("kept_gem"), pendingElements(workspace));

				delete.addProperty("elementId", elementId(kept));
				execute(session, 3, Operation.DELETE_MOD_ELEMENT, delete);
				assertEquals(List.of(), pendingElements(workspace));
			}
		}
	}

	private static MCreatorWorkspaceSession attach(Workspace workspace, AtomicReference<RevisionedWorkspaceStore> store)
			throws Exception {
		assertTrue(workspace.getGenerator().generateBase());
		return MCreatorWorkspaceSession.attach(workspace, registered -> {
			store.set(registered);
			return new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID);
		}, Clock.systemUTC(), UUID::randomUUID);
	}

	private static JsonObject execute(MCreatorWorkspaceSession session, long revision, Operation operation,
			JsonObject payload) {
		var result = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), revision,
				operation, payload)).result();
		assertEquals("committed", result.status(), operation + ": " + result.diagnostics());
		return result.data().getAsJsonObject();
	}

	private static String elementId(JsonObject data) {
		return data.getAsJsonObject("element").get("id").getAsString();
	}

	private static List<String> languageRegistryKeys(RevisionedWorkspaceStore store, UUID workspaceId) {
		return store.read(workspaceId).orElseThrow().registries().getAsJsonArray("languageKeys").asList().stream()
				.map(entry -> entry.getAsJsonObject().get("key").getAsString()).toList();
	}

	private static List<String> pendingElements(Workspace workspace) throws Exception {
		JsonObject metadata = savedWorkspace(workspace).getAsJsonObject("metadata");
		if (metadata == null || !metadata.has(MCreatorGenerationPreparation.PENDING)) return List.of();
		JsonArray elements = metadata.getAsJsonObject(MCreatorGenerationPreparation.PENDING).getAsJsonArray("elements");
		return elements.asList().stream().map(element -> element.getAsString()).toList();
	}

	private static JsonObject savedValues(Workspace workspace, String name) throws Exception {
		for (var raw : savedWorkspace(workspace).getAsJsonArray("mod_elements")) {
			JsonObject element = raw.getAsJsonObject();
			if (name.equals(element.get("name").getAsString()))
				return element.getAsJsonObject("metadata").getAsJsonObject(MCreatorWorkspaceMutationGateway.ELEMENT_VALUES_METADATA);
		}
		throw new AssertionError("No saved element " + name);
	}

	private static JsonObject savedDefinition(Path document, String name) throws Exception {
		return JsonParser.parseString(Files.readString(document.resolveSibling("elements").resolve(name + ".mod.json")))
				.getAsJsonObject().getAsJsonObject("definition");
	}

	private static JsonObject savedLanguage(Workspace workspace) throws Exception {
		return savedWorkspace(workspace).getAsJsonObject("language_map").getAsJsonObject("en_us");
	}

	private static JsonObject savedWorkspace(Workspace workspace) throws Exception {
		return JsonParser.parseString(Files.readString(workspace.getFileManager().getWorkspaceFile().toPath()))
				.getAsJsonObject();
	}

	private static JsonObject json(String text) {
		return JsonParser.parseString(text).getAsJsonObject();
	}

	private Workspace workspace(String name) throws Exception {
		var settings = new WorkspaceSettings(name);
		settings.setModName("Removal Check"); settings.setVersion("1.0.0"); settings.setCurrentGenerator("fabric-1.21.1");
		Files.createDirectories(root.resolve(name));
		return Workspace.createWorkspace(root.resolve(name).resolve(name + ".mcreator").toFile(), settings);
	}
}
