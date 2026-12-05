package dev.copperbench.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.workspace.UnknownFieldPreservingJsonMerge;
import dev.copperbench.core.workspace.UnknownFieldPreservingJsonStore;
import dev.copperbench.core.workspace.ProductMetadataManager;
import dev.copperbench.core.workspace.WorkspaceFileLease;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WorkspacePersistenceFoundationTest {

	@TempDir Path temporaryDirectory;

	@Test void productMetadataRoundTripPreservesUnknownUpstreamAndPluginFields() throws Exception {
		Path workspaceFile = temporaryDirectory.resolve("sample.mcreator");
		String original = """
				{
				  "workspaceSettings": { "modName": "Copper Trails", "futureFlag": true },
				  "plugin.example": { "nested": [1, { "opaque": "keep-me" }] },
				  "unknownTopLevel": 73
				}
				""";
		Files.writeString(workspaceFile, original, StandardCharsets.UTF_8);
		UnknownFieldPreservingJsonStore store = new UnknownFieldPreservingJsonStore();

		store.updateProductMetadata(workspaceFile, metadata -> {
			metadata.addProperty("schemaVersion", 1);
			metadata.addProperty("revision", 42);
			return metadata;
		});

		JsonObject result = store.read(workspaceFile);
		assertTrue(result.getAsJsonObject("workspaceSettings").get("futureFlag").getAsBoolean());
		assertEquals("keep-me", result.getAsJsonObject("plugin.example").getAsJsonArray("nested").get(1)
				.getAsJsonObject().get("opaque").getAsString());
		assertEquals(73, result.get("unknownTopLevel").getAsInt());
		assertEquals(42, result.getAsJsonObject(UnknownFieldPreservingJsonStore.PRODUCT_NAMESPACE)
				.get("revision").getAsInt());
	}

	@Test void modelSavePreservesNestedAndIdentityMatchedArrayFields() {
		JsonObject existing = JsonParser.parseString("""
				{
				  "settings": { "known": "old", "future": 17 },
				  "elements": [
				    { "name": "second", "known": 2, "pluginField": "keep-second" },
				    { "name": "first", "known": 1, "pluginField": "keep-first" },
				    { "name": "removed", "known": 0, "pluginField": "drop-with-element" }
				  ]
				}
				""").getAsJsonObject();
		JsonObject generated = JsonParser.parseString("""
				{
				  "settings": { "known": "new" },
				  "elements": [
				    { "name": "first", "known": 11 },
				    { "name": "second", "known": 22 }
				  ]
				}
				""").getAsJsonObject();

		JsonObject merged = UnknownFieldPreservingJsonMerge.merge(existing, generated).getAsJsonObject();

		assertEquals("new", merged.getAsJsonObject("settings").get("known").getAsString());
		assertEquals(17, merged.getAsJsonObject("settings").get("future").getAsInt());
		assertEquals("first", merged.getAsJsonArray("elements").get(0).getAsJsonObject().get("name").getAsString());
		assertEquals("keep-first", merged.getAsJsonArray("elements").get(0).getAsJsonObject()
				.get("pluginField").getAsString());
		assertEquals(2, merged.getAsJsonArray("elements").size());
	}

	@Test void knownNullFieldsAreClearedWhileUnknownFieldsRemain() throws Exception {
		Path file = temporaryDirectory.resolve("known-null.json");
		Files.writeString(file, "{\"settings\":{\"known\":\"old\",\"future\":17}}", StandardCharsets.UTF_8);

		String merged = UnknownFieldPreservingJsonMerge.mergeExistingFile(file, "{\"settings\":{}}",
				"{\"settings\":{\"known\":null}}", new com.google.gson.Gson());
		JsonObject result = JsonParser.parseString(merged).getAsJsonObject().getAsJsonObject("settings");

		assertFalse(result.has("known"));
		assertEquals(17, result.get("future").getAsInt());
	}

	@Test void savingAnUnchangedWorkspaceKeepsItsBytesWhenFieldsFollowTheTagMap() throws Exception {
		// Core appends its namespace after the fields MCreator wrote. The saved bytes are part of the GameTest
		// input fingerprint, so saving an unchanged model must not move the tag map behind that namespace.
		Path file = temporaryDirectory.resolve("stable.mcreator");
		var gson = new com.google.gson.GsonBuilder().setPrettyPrinting().create();
		String model = "{\"tag_elements\":{\"ITEMS:mod:kept\":[\"Items.STICK\"]},\"language_map\":{}}";
		String saved = gson.toJson(JsonParser.parseString("{\"tag_elements\":{\"ITEMS:mod:kept\":[\"Items.STICK\"]},"
				+ "\"language_map\":{},\"dev.copperbench\":{\"revision\":2}}"));
		Files.writeString(file, saved, StandardCharsets.UTF_8);

		assertEquals(saved, UnknownFieldPreservingJsonMerge.mergeExistingFile(file, model, model, gson));
	}

	@Test void savingAWorkspaceDropsRetiredTagsAndKeepsTheTagMapInPlace() throws Exception {
		Path file = temporaryDirectory.resolve("retired.mcreator");
		Files.writeString(file, "{\"tag_elements\":{\"ITEMS:mod:old\":[\"Items.STICK\"],\"ITEMS:mod:kept\":[\"Items.BREAD\"]},"
				+ "\"dev.copperbench\":{\"revision\":2}}", StandardCharsets.UTF_8);
		String model = "{\"tag_elements\":{\"ITEMS:mod:kept\":[\"Items.BREAD\"]}}";

		String merged = UnknownFieldPreservingJsonMerge.mergeExistingFile(file, model, model, new com.google.gson.Gson());

		assertEquals("{\"tag_elements\":{\"ITEMS:mod:kept\":[\"Items.BREAD\"]},\"dev.copperbench\":{\"revision\":2}}", merged);
	}

	@Test void removedMapKeysLeaveTheFileWhileUnknownObjectFieldsStay() throws Exception {
		// Language keys, tab order, metadata and item custom properties are maps: their keys are data, not fields.
		Path file = temporaryDirectory.resolve("maps.mcreator");
		Files.writeString(file, """
				{"settings":{"known":"old","future":17},
				"language":{"en_us":{"item.mod.kept":"Kept","item.mod.deleted":"Deleted"},"de_de":{"item.mod.deleted":"Weg"}},
				"rows":[{"name":"first","values":{"a":1,"b":2},"pluginField":"keep"}]}""", StandardCharsets.UTF_8);
		var model = new MapModel();
		model.settings.known = "new";
		model.language.put("en_us", new java.util.LinkedHashMap<>(java.util.Map.of("item.mod.kept", "Kept")));
		model.rows.add(new MapModel.Row("first", java.util.Map.of("a", 1)));
		var gson = new com.google.gson.Gson();
		var shape = new com.google.gson.GsonBuilder().serializeNulls()
				.registerTypeAdapterFactory(UnknownFieldPreservingJsonMerge.MAP_SHAPE).create();

		String merged = UnknownFieldPreservingJsonMerge.mergeExistingFile(file, gson.toJson(model), shape.toJson(model), gson);
		JsonObject result = JsonParser.parseString(merged).getAsJsonObject();

		assertEquals(JsonParser.parseString("{\"en_us\":{\"item.mod.kept\":\"Kept\"}}"), result.get("language"));
		assertEquals(17, result.getAsJsonObject("settings").get("future").getAsInt());
		JsonObject row = result.getAsJsonArray("rows").get(0).getAsJsonObject();
		assertEquals(JsonParser.parseString("{\"a\":1}"), row.get("values"));
		assertEquals("keep", row.get("pluginField").getAsString());
		assertFalse(merged.contains("dev.copperbench.map"), merged);
	}

	private static final class MapModel {
		final Settings settings = new Settings();
		final java.util.LinkedHashMap<String, java.util.LinkedHashMap<String, String>> language = new java.util.LinkedHashMap<>();
		final java.util.List<Row> rows = new java.util.ArrayList<>();

		private static final class Settings {
			String known;
		}

		private record Row(String name, java.util.Map<String, Integer> values) {
		}
	}

	@Test void onlyOneWriterLeaseCanBeHeldForAWorkspace() throws Exception {
		try (WorkspaceFileLease first = WorkspaceFileLease.tryAcquire(temporaryDirectory).orElseThrow()) {
			assertFalse(WorkspaceFileLease.tryAcquire(temporaryDirectory).isPresent());
		}
		try (WorkspaceFileLease ignored = WorkspaceFileLease.tryAcquire(temporaryDirectory).orElseThrow()) {
			assertTrue(Files.exists(temporaryDirectory.resolve(".copperbench/workspace.write.lock")));
		}
	}

	@Test void metadataMigrationCreatesStableIdentityAndRejectsStaleRevision() throws Exception {
		Path workspaceFile = temporaryDirectory.resolve("metadata.mcreator");
		Files.writeString(workspaceFile, "{\"upstream\":{\"opaque\":true}}", StandardCharsets.UTF_8);
		ProductMetadataManager manager = new ProductMetadataManager(new UnknownFieldPreservingJsonStore());
		java.util.UUID workspaceId = java.util.UUID.fromString("11111111-1111-4111-8111-111111111119");

		try (WorkspaceFileLease lease = WorkspaceFileLease.tryAcquire(temporaryDirectory).orElseThrow()) {
			ProductMetadataManager.Metadata created = manager.loadOrCreate(workspaceFile, workspaceId, lease);
			ProductMetadataManager.Metadata advanced = manager.advanceRevision(workspaceFile, workspaceId, 0, lease);

			assertEquals(ProductMetadataManager.CURRENT_SCHEMA_VERSION, created.schemaVersion());
			assertEquals(workspaceId, created.workspaceId());
			assertEquals(1, advanced.revision());
			assertThrows(ProductMetadataManager.RevisionConflictException.class,
					() -> manager.advanceRevision(workspaceFile, workspaceId, 0, lease));
		}
		assertTrue(new UnknownFieldPreservingJsonStore().read(workspaceFile).getAsJsonObject("upstream")
				.get("opaque").getAsBoolean());
	}

	@Test void metadataFactoryReusesThePersistedWorkspaceIdentity() throws Exception {
		Path workspaceFile = temporaryDirectory.resolve("stable-identity.mcreator");
		Files.writeString(workspaceFile, "{}", StandardCharsets.UTF_8);
		ProductMetadataManager manager = new ProductMetadataManager(new UnknownFieldPreservingJsonStore());
		java.util.UUID firstId = java.util.UUID.fromString("11111111-1111-4111-8111-111111111120");
		java.util.UUID ignoredReplacement = java.util.UUID.fromString("11111111-1111-4111-8111-111111111121");

		try (WorkspaceFileLease lease = WorkspaceFileLease.tryAcquire(temporaryDirectory).orElseThrow()) {
			ProductMetadataManager.Metadata created = manager.loadOrCreate(workspaceFile, () -> firstId, lease);
			ProductMetadataManager.Metadata reopened = manager.loadOrCreate(workspaceFile,
					() -> ignoredReplacement, lease);

			assertEquals(firstId, created.workspaceId());
			assertEquals(firstId, reopened.workspaceId());
		}
	}

	@Test void openingExistingMetadataPreservesExactBytesAndModificationTime() throws Exception {
		Path workspaceFile = temporaryDirectory.resolve("unchanged.mcreator");
		java.util.UUID workspaceId = java.util.UUID.fromString("11111111-1111-4111-8111-111111111122");
		String original = "{ \"upstream\": {\"opaque\":true}, \"dev.copperbench\": {"
				+ "\"schemaVersion\":1,\"workspaceId\":\"" + workspaceId
				+ "\",\"revision\":7,\"plugin.future\":{\"nested\":[1,2]}} }\r\n";
		Files.writeString(workspaceFile, original, StandardCharsets.UTF_8);
		Files.setLastModifiedTime(workspaceFile, FileTime.fromMillis(1_600_000_000_000L));
		FileTime modified = Files.getLastModifiedTime(workspaceFile);
		ProductMetadataManager manager = new ProductMetadataManager(new UnknownFieldPreservingJsonStore());

		try (WorkspaceFileLease lease = WorkspaceFileLease.tryAcquire(temporaryDirectory).orElseThrow()) {
			ProductMetadataManager.Metadata reopened = manager.loadOrCreate(workspaceFile, () -> {
				throw new AssertionError("An existing workspace must not request a replacement identity");
			}, lease);
			assertEquals(workspaceId, reopened.workspaceId());
			assertEquals(7, reopened.revision());
		}
		assertArrayEquals(original.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(workspaceFile));
		assertEquals(modified, Files.getLastModifiedTime(workspaceFile));
	}

	@Test void anEmptyReplacementStillCreatesAMissingProductNamespace() throws Exception {
		Path workspaceFile = temporaryDirectory.resolve("missing-namespace.mcreator");
		Files.writeString(workspaceFile, "{\"upstream\":17}", StandardCharsets.UTF_8);
		UnknownFieldPreservingJsonStore store = new UnknownFieldPreservingJsonStore();

		store.updateProductMetadata(workspaceFile, metadata -> metadata);

		JsonObject stored = store.read(workspaceFile);
		assertEquals(new JsonObject(), stored.get(UnknownFieldPreservingJsonStore.PRODUCT_NAMESPACE));
		assertEquals(17, stored.get("upstream").getAsInt());
	}
}
